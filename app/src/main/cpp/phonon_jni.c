/*
 * Phonon PT Android - ponte JNI entre o Kotlin e a libptts_ffi (Phonon, Gradium).
 *
 * - A libptts_ffi é aberta com dlopen. No arm64 existem duas versões:
 *     libptts_ffi_fast.so  (dotprod + fp16: mais rápida e gasta menos energia)
 *     libptts_ffi.so       (compatível com qualquer arm64, e única nos demais ABIs)
 *   A escolha é feita pela CPU do aparelho (getauxval), evitando travar
 *   aparelhos antigos com instruções que eles não têm.
 * - Se a biblioteca não existir para o ABI (ex.: 32 bits sem build), o app
 *   continua abrindo e informa o motivo, em vez de fechar.
 * - Os protótipos vêm do ptts.h oficial (copiado pelo script de build), então
 *   os tipos sempre batem com a versão compilada da biblioteca.
 */
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <unistd.h>
#include <dlfcn.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "ptts.h"
#include "phonon_dsp.h"
#include <math.h>

#ifdef __ANDROID__
#include <android/log.h>
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "PhononPT", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "PhononPT", __VA_ARGS__)
#else
#define LOGI(...) (fprintf(stderr, __VA_ARGS__), fputc('\n', stderr))
#define LOGE(...) (fprintf(stderr, __VA_ARGS__), fputc('\n', stderr))
#endif

#if defined(__aarch64__) && defined(__ANDROID__)
#include <sys/auxv.h>
#ifndef HWCAP_ASIMDDP
#define HWCAP_ASIMDDP (1 << 20)
#endif
#ifndef HWCAP_FPHP
#define HWCAP_FPHP (1 << 9)
#endif
#ifndef HWCAP_ASIMDHP
#define HWCAP_ASIMDHP (1 << 10)
#endif
#endif

#define SAMPLE_RATE 24000

static void *g_lib = NULL;
static char g_variant[96] = "";
static __typeof__(ptts_new) *p_new = NULL;
static __typeof__(ptts_free) *p_free = NULL;
static __typeof__(ptts_speak) *p_speak = NULL;
static __typeof__(ptts_set_voice) *p_set_voice = NULL;
static __typeof__(ptts_last_error) *p_last_error = NULL;

/* Pedido de parada: o Kotlin incrementa a cada onStop(). Cada fala guarda o valor do
 * começo e para assim que ele muda, mesmo enquanto ainda junta o buffer inicial
 * (antes a parada só era vista quando o áudio começava a sair, e falas descartadas
 * ao varrer a tela/digitar continuavam sendo geradas, acumulando atraso). */
static volatile int g_stop_gen = 0;

JNIEXPORT void JNICALL
Java_com_phononpt_tts_engine_NativeEngine_nativeStop(JNIEnv *env, jclass cls) {
	(void)env; (void)cls;
	__atomic_add_fetch(&g_stop_gen, 1, __ATOMIC_SEQ_CST);
}

static double now_s(void) {
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return ts.tv_sec + ts.tv_nsec / 1e9;
}

static bool cpu_has_fast_features(void) {
#if defined(__aarch64__) && defined(__ANDROID__)
	unsigned long hw = getauxval(AT_HWCAP);
	return (hw & HWCAP_ASIMDDP) && (hw & HWCAP_FPHP) && (hw & HWCAP_ASIMDHP);
#else
	return false;
#endif
}

#define LOAD_SYM(var, name) \
	do { *(void **)(&var) = dlsym(g_lib, name); if (!var) { snprintf(err, sizeof err, "símbolo ausente: %s", name); goto fail; } } while (0)

JNIEXPORT jstring JNICALL
Java_com_phononpt_tts_engine_NativeEngine_nativeLoad(JNIEnv *env, jclass cls) {
	(void)cls;
	char err[512];
	if (g_lib) return (*env)->NewStringUTF(env, g_variant);
	const char *candidates[2];
	int nc = 0;
	if (cpu_has_fast_features()) candidates[nc++] = "libptts_ffi_fast.so";
	candidates[nc++] = "libptts_ffi.so";
	err[0] = 0;
	for (int i = 0; i < nc && !g_lib; i++) {
		g_lib = dlopen(candidates[i], RTLD_NOW | RTLD_LOCAL);
		if (g_lib) {
			snprintf(g_variant, sizeof g_variant, "%s", candidates[i]);
		} else {
			const char *e = dlerror();
			snprintf(err, sizeof err, "%s", e ? e : "dlopen falhou");
		}
	}
	if (!g_lib) {
		LOGE("libptts_ffi indisponível: %s", err);
		char msg[600];
		snprintf(msg, sizeof msg, "ERRO: %s", err);
		return (*env)->NewStringUTF(env, msg);
	}
	LOAD_SYM(p_new, "ptts_new");
	LOAD_SYM(p_free, "ptts_free");
	LOAD_SYM(p_speak, "ptts_speak");
	LOAD_SYM(p_set_voice, "ptts_set_voice");
	LOAD_SYM(p_last_error, "ptts_last_error");
	LOGI("Phonon carregado: %s", g_variant);
	return (*env)->NewStringUTF(env, g_variant);
fail:
	dlclose(g_lib);
	g_lib = NULL;
	{
		char msg[600];
		snprintf(msg, sizeof msg, "ERRO: %s", err);
		return (*env)->NewStringUTF(env, msg);
	}
}

JNIEXPORT jlong JNICALL
Java_com_phononpt_tts_engine_NativeEngine_nativeCreate(JNIEnv *env, jclass cls, jstring jdir, jstring jlang) {
	(void)cls;
	if (!p_new) return 0;
	if (!jdir || !jlang) return 0;
	const char *dir = (*env)->GetStringUTFChars(env, jdir, NULL);
	const char *lang = (*env)->GetStringUTFChars(env, jlang, NULL);
	PttsHandle *h = (dir && lang) ? p_new(dir, PTTS_UNIT_CPU, lang) : NULL;
	if (dir) (*env)->ReleaseStringUTFChars(env, jdir, dir);
	if (lang) (*env)->ReleaseStringUTFChars(env, jlang, lang);
	return (jlong)(intptr_t)h;
}

JNIEXPORT void JNICALL
Java_com_phononpt_tts_engine_NativeEngine_nativeFree(JNIEnv *env, jclass cls, jlong h) {
	(void)env; (void)cls;
	if (h && p_free) p_free((PttsHandle *)(intptr_t)h);
}

JNIEXPORT void JNICALL
Java_com_phononpt_tts_engine_NativeEngine_nativeSetVoice(JNIEnv *env, jclass cls, jlong h, jstring jname) {
	(void)cls;
	if (!h || !p_set_voice || !jname) return;
	const char *name = (*env)->GetStringUTFChars(env, jname, NULL);
	if (!name) return;
	if (!p_set_voice((PttsHandle *)(intptr_t)h, name)) LOGE("ptts_set_voice falhou: %s", name);
	(*env)->ReleaseStringUTFChars(env, jname, name);
}

JNIEXPORT jstring JNICALL
Java_com_phononpt_tts_engine_NativeEngine_nativeLastError(JNIEnv *env, jclass cls, jlong h) {
	(void)cls;
	if (!p_last_error) return (*env)->NewStringUTF(env, "biblioteca não carregada");
	const char *e = p_last_error((PttsHandle *)(intptr_t)h);
	return (*env)->NewStringUTF(env, e ? e : "");
}

/* ------------------------------------------------------------------ */
/* Fala                                                                 */
/* ------------------------------------------------------------------ */

typedef struct {
	JNIEnv *env;
	jobject sink;
	jmethodID onAudio;
	jbyteArray jbuf;
	int chunkSamples;
	uint8_t *bytes;
	Chain chain;
	FBuf pending;
	long prebuffer;     /* amostras a juntar antes de tocar; -1 = frase inteira */
	bool flowing;
	bool stop;
	bool trimTail;      /* segura o silêncio final (para pausas controladas) */
	int keepTail;
	double sentSamples;
	double cbTime;      /* tempo gasto dentro do callback (esperando o Android) */
	float silence;
	bool oom;
	int startGen;
	int outRate;        /* taxa de saída (24000 = a do modelo, sem reamostrar) */
	bool useOutRs;
	Resampler outRs;
	FBuf tmp;
	bool captureRaw;    /* guarda o áudio bruto do modelo (para o cache que vale em qualquer velocidade) */
	FBuf raw;
} Ctx;

static long last_loud(const FBuf *b, float thr) {
	for (long i = (long)b->len - 1; i >= 0; i--)
		if (b->data[i] > thr || b->data[i] < -thr) return i;
	return -1;
}

static void emit(Ctx *c, bool final) {
	size_t sendable = c->pending.len;
	if (c->trimTail) {
		long L = last_loud(&c->pending, c->silence);
		size_t limit = L < 0 ? 0 : (size_t)(L + 1 + c->keepTail);
		if (limit < sendable) sendable = limit;
	}
	size_t off = 0;
	while (off < sendable && !c->stop) {
		size_t n = sendable - off;
		if (n > (size_t)c->chunkSamples) n = (size_t)c->chunkSamples;
		float_to_pcm16le(c->pending.data + off, n, c->bytes);
		(*c->env)->SetByteArrayRegion(c->env, c->jbuf, 0, (jsize)(n * 2), (const jbyte *)c->bytes);
		jboolean ok = (*c->env)->CallBooleanMethod(c->env, c->sink, c->onAudio, c->jbuf, (jint)(n * 2));
		if ((*c->env)->ExceptionCheck(c->env) || !ok) {
			c->stop = true;
			break;
		}
		off += n;
		c->sentSamples += (double)n;
	}
	if (final) fbuf_clear(&c->pending);
	else fbuf_drop_front(&c->pending, off);
}

static bool on_audio(const float *pcm, size_t n, void *user) {
	Ctx *c = (Ctx *)user;
	if (c->stop) return false;
	if (__atomic_load_n(&g_stop_gen, __ATOMIC_SEQ_CST) != c->startGen) { c->stop = true; return false; }
	if (c->captureRaw) {
		if (c->raw.len + n > (size_t)SAMPLE_RATE * 30 || !fbuf_append(&c->raw, pcm, n)) c->captureRaw = false;
	}
	double t0 = now_s();
	bool okp;
	if (c->useOutRs) {
		fbuf_clear(&c->tmp);
		okp = chain_process(&c->chain, pcm, n, &c->tmp) &&
			resampler_process(&c->outRs, c->tmp.data, c->tmp.len, &c->pending);
	} else {
		okp = chain_process(&c->chain, pcm, n, &c->pending);
	}
	if (!okp) {
		c->oom = true;
		c->stop = true;
		return false;
	}
	if (!c->flowing) {
		if (c->prebuffer >= 0 && (long)c->pending.len >= c->prebuffer) c->flowing = true;
		else { c->cbTime += now_s() - t0; return true; }
	}
	emit(c, false);
	c->cbTime += now_s() - t0;
	return !c->stop;
}

/*
 * stats (float[3]): [0] segundos de áudio entregues, [1] segundos gastos gerando
 * (sem contar a espera pelo Android), [2] 1 se foi interrompido.
 */
/*
 * Núcleo comum: a fala vem do modelo (text) ou de um áudio bruto já guardado (pcm,
 * 24 kHz). Nos dois casos passa pelo mesmo processamento (velocidade, tom, volume,
 * otimização do volume, taxa de saída) e é entregue ao Kotlin em pedaços.
 */
static jboolean speak_common(JNIEnv *env, jlong h, const char *text, const jshort *pcm, jsize pcmLen,
		jobject sink, jfloat stretch, jfloat pitch, jfloat volume, jboolean trimLead, jboolean trimTail,
		jint prebufferSamples, jint chunkBytes, jint outRate, jfloat normTarget, jfloat normLevel,
		jfloatArray jstats, jobjectArray rawOut) {
	Ctx c;
	memset(&c, 0, sizeof c);
	c.startGen = __atomic_load_n(&g_stop_gen, __ATOMIC_SEQ_CST);
	c.outRate = (outRate >= 8000 && outRate <= 192000) ? outRate : SAMPLE_RATE;
	c.useOutRs = c.outRate != SAMPLE_RATE;
	fbuf_init(&c.tmp);
	fbuf_init(&c.raw);
	fbuf_init(&c.pending);
	c.captureRaw = rawOut != NULL && text != NULL;
	if (c.useOutRs) resampler_init(&c.outRs, (double)SAMPLE_RATE / (double)c.outRate);
	c.env = env;
	c.sink = sink;
	jclass sinkCls = (*env)->GetObjectClass(env, sink);
	c.onAudio = (*env)->GetMethodID(env, sinkCls, "onAudio", "([BI)Z");
	(*env)->DeleteLocalRef(env, sinkCls);
	c.chunkSamples = chunkBytes / 2 > 240 ? chunkBytes / 2 : 240;
	c.jbuf = c.onAudio ? (*env)->NewByteArray(env, c.chunkSamples * 2) : NULL;
	c.bytes = (uint8_t *)malloc((size_t)c.chunkSamples * 2);
	c.prebuffer = prebufferSamples;
	c.trimTail = trimTail;
	c.keepTail = c.outRate * 20 / 1000;
	c.silence = 0.012f;
	bool chainOk = c.jbuf && c.bytes && chain_init(&c.chain, SAMPLE_RATE, stretch, pitch, volume, trimLead);
	double genTime = 0;
	if (chainOk) {
		if (normTarget != 0.0f) chain_set_normalize(&c.chain, normTarget, normLevel);
		double t0 = now_s();
		if (text) {
			PttsResult result;
			memset(&result, 0, sizeof result);
			(void)p_speak((PttsHandle *)(intptr_t)h, text, on_audio, &c, &result);
		} else {
			float block[1920];
			for (jsize off = 0; off < pcmLen && !c.stop; ) {
				jsize n = pcmLen - off < 1920 ? pcmLen - off : 1920;
				for (jsize k = 0; k < n; k++) block[k] = pcm[off + k] / 32768.0f;
				if (!on_audio(block, (size_t)n, &c)) break;
				off += n;
			}
		}
		genTime = now_s() - t0 - c.cbTime;
		if (!c.stop) {
			if (c.useOutRs) {
				fbuf_clear(&c.tmp);
				if (chain_flush(&c.chain, &c.tmp)) resampler_process(&c.outRs, c.tmp.data, c.tmp.len, &c.pending);
			} else {
				chain_flush(&c.chain, &c.pending);
			}
			emit(&c, true);
		}
		if (jstats && (*env)->GetArrayLength(env, jstats) >= 4) {
			jfloat st[4] = { (jfloat)(c.sentSamples / c.outRate), (jfloat)(genTime > 0 ? genTime : 0), c.stop ? 1.0f : 0.0f,
				chain_level(&c.chain) };
			(*env)->SetFloatArrayRegion(env, jstats, 0, 4, st);
		}
		/* áudio bruto completo (fala não interrompida): devolve para o cache */
		if (rawOut && c.captureRaw && !c.stop && c.raw.len > 0 && (*env)->GetArrayLength(env, rawOut) >= 1) {
			jshortArray arr = (*env)->NewShortArray(env, (jsize)c.raw.len);
			if (arr) {
				jshort *dst = (*env)->GetShortArrayElements(env, arr, NULL);
				if (dst) {
					for (size_t k = 0; k < c.raw.len; k++) {
						float v = c.raw.data[k];
						if (v > 1.0f) v = 1.0f; else if (v < -1.0f) v = -1.0f;
						dst[k] = (jshort)lrintf(v * 32767.0f);
					}
					(*env)->ReleaseShortArrayElements(env, arr, dst, 0);
					(*env)->SetObjectArrayElement(env, rawOut, 0, arr);
				}
				(*env)->DeleteLocalRef(env, arr);
			}
		}
		chain_free(&c.chain);
	}
	if (c.useOutRs) resampler_free(&c.outRs);
	fbuf_free(&c.tmp);
	fbuf_free(&c.raw);
	fbuf_free(&c.pending);
	free(c.bytes);
	if (c.jbuf) (*env)->DeleteLocalRef(env, c.jbuf);
	if (!chainOk) return JNI_FALSE;
	if (c.oom) LOGE("memória insuficiente no processamento de áudio");
	return c.sentSamples > 0 || !c.stop ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_phononpt_tts_engine_NativeEngine_nativeSpeak(JNIEnv *env, jclass cls, jlong h, jstring jtext,
		jobject sink, jfloat stretch, jfloat pitch, jfloat volume, jboolean trimLead, jboolean trimTail,
		jint prebufferSamples, jint chunkBytes, jint outRate, jfloat normTarget, jfloat normLevel,
		jfloatArray jstats, jobjectArray rawOut) {
	(void)cls;
	if (!h || !p_speak || !jtext || !sink) return JNI_FALSE;
	const char *text = (*env)->GetStringUTFChars(env, jtext, NULL);
	if (!text) return JNI_FALSE;
	jboolean r = speak_common(env, h, text, NULL, 0, sink, stretch, pitch, volume, trimLead, trimTail,
		prebufferSamples, chunkBytes, outRate, normTarget, normLevel, jstats, rawOut);
	(*env)->ReleaseStringUTFChars(env, jtext, text);
	return r;
}

/* Toca um áudio bruto já guardado (24 kHz) com a velocidade, o tom e o volume de agora. */
JNIEXPORT jboolean JNICALL
Java_com_phononpt_tts_engine_NativeEngine_nativePlayRaw(JNIEnv *env, jclass cls, jshortArray jpcm,
		jobject sink, jfloat stretch, jfloat pitch, jfloat volume, jboolean trimLead, jboolean trimTail,
		jint chunkBytes, jint outRate, jfloat normTarget, jfloat normLevel, jfloatArray jstats) {
	(void)cls;
	if (!jpcm || !sink) return JNI_FALSE;
	jsize n = (*env)->GetArrayLength(env, jpcm);
	jshort *pcm = (*env)->GetShortArrayElements(env, jpcm, NULL);
	if (!pcm) return JNI_FALSE;
	jboolean r = speak_common(env, 0, NULL, pcm, n, sink, stretch, pitch, volume, trimLead, trimTail,
		0, chunkBytes, outRate, normTarget, normLevel, jstats, NULL);
	(*env)->ReleaseShortArrayElements(env, jpcm, pcm, JNI_ABORT);
	return r;
}

JNIEXPORT jstring JNICALL
Java_com_phononpt_tts_engine_NativeEngine_nativeCpuInfo(JNIEnv *env, jclass cls) {
	(void)cls;
	char buf[256];
	snprintf(buf, sizeof buf, "ABI de %d bits; recursos rápidos (dotprod/fp16): %s; biblioteca: %s",
		(int)(sizeof(void *) * 8), cpu_has_fast_features() ? "sim" : "não", g_variant[0] ? g_variant : "não carregada");
	return (*env)->NewStringUTF(env, buf);
}

/* Prende a thread atual aos núcleos indicados (lista vazia = todos os núcleos).
 * As threads criadas depois por ela (as do rayon) herdam essa máscara. */
JNIEXPORT jboolean JNICALL
Java_com_phononpt_tts_engine_NativeEngine_nativeSetAffinity(JNIEnv *env, jclass cls, jintArray jcpus) {
	(void)cls;
	cpu_set_t set;
	CPU_ZERO(&set);
	jsize n = jcpus ? (*env)->GetArrayLength(env, jcpus) : 0;
	if (n == 0) {
		long total = sysconf(_SC_NPROCESSORS_CONF);
		if (total < 1) total = 1;
		for (long i = 0; i < total && i < CPU_SETSIZE; i++) CPU_SET((int)i, &set);
	} else {
		jint *c = (*env)->GetIntArrayElements(env, jcpus, NULL);
		if (!c) return JNI_FALSE;
		for (jsize i = 0; i < n; i++) if (c[i] >= 0 && c[i] < CPU_SETSIZE) CPU_SET(c[i], &set);
		(*env)->ReleaseIntArrayElements(env, jcpus, c, JNI_ABORT);
	}
	if (sched_setaffinity(0, sizeof set, &set) != 0) {
		LOGE("sched_setaffinity falhou");
		return JNI_FALSE;
	}
	return JNI_TRUE;
}
