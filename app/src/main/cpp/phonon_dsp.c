/*
 * Phonon PT Android - processamento de áudio (ver phonon_dsp.h).
 */
#include "phonon_dsp.h"

#include <math.h>
#include <stdlib.h>
#include <string.h>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

/* ------------------------------------------------------------------ */
/* Buffer de floats                                                     */
/* ------------------------------------------------------------------ */

void fbuf_init(FBuf *b) { b->data = NULL; b->len = 0; b->cap = 0; }

void fbuf_free(FBuf *b) { free(b->data); fbuf_init(b); }

void fbuf_clear(FBuf *b) { b->len = 0; }

static bool fbuf_reserve(FBuf *b, size_t need) {
	if (need <= b->cap) return true;
	size_t cap = b->cap ? b->cap : 4096;
	while (cap < need) cap *= 2;
	float *p = (float *)realloc(b->data, cap * sizeof(float));
	if (!p) return false;
	b->data = p;
	b->cap = cap;
	return true;
}

bool fbuf_append(FBuf *b, const float *src, size_t n) {
	if (!n) return true;
	if (!fbuf_reserve(b, b->len + n)) return false;
	memcpy(b->data + b->len, src, n * sizeof(float));
	b->len += n;
	return true;
}

void fbuf_drop_front(FBuf *b, size_t n) {
	if (n >= b->len) { b->len = 0; return; }
	memmove(b->data, b->data + n, (b->len - n) * sizeof(float));
	b->len -= n;
}

/* ------------------------------------------------------------------ */
/* WSOLA: velocidade sem mudar o tom                                    */
/* ------------------------------------------------------------------ */

bool stretcher_init(Stretcher *s, int sampleRate, double speed) {
	memset(s, 0, sizeof(*s));
	s->N = (int)(sampleRate * 0.030);    /* janela de 30 ms */
	s->Hs = s->N / 2;
	s->Ha = s->Hs * speed;
	s->tol = (int)(sampleRate * 0.006);  /* busca de ±6 ms */
	s->win = (float *)malloc(sizeof(float) * s->N);
	s->ola = (float *)calloc(s->N, sizeof(float));
	s->corrTmp = NULL;
	if (!s->win || !s->ola) return false;
	for (int i = 0; i < s->N; i++)
		s->win[i] = (float)(0.5 - 0.5 * cos(2.0 * M_PI * i / s->N));  /* Hann periódica */
	fbuf_init(&s->in);
	/* começa com tol amostras de silêncio para a primeira busca */
	float *z = (float *)calloc(s->tol, sizeof(float));
	if (!z) return false;
	fbuf_append(&s->in, z, s->tol);
	free(z);
	s->pos = s->tol;
	s->prev = -1;
	return true;
}

void stretcher_free(Stretcher *s) {
	free(s->win);
	free(s->ola);
	free(s->corrTmp);
	fbuf_free(&s->in);
	memset(s, 0, sizeof(*s));
}

/* melhor deslocamento em [-tol, tol] por correlação cruzada */
static long best_offset(const float *region, const float *natural, int N, int tol) {
	double best = -1e30;
	long bestK = 0;
	for (int k = 0; k <= 2 * tol; k++) {
		const float *a = region + k;
		double acc = 0.0;
		for (int i = 0; i < N; i += 2)  /* subamostra 2x: metade do custo, mesma escolha na prática */
			acc += (double)a[i] * natural[i];
		if (acc > best) { best = acc; bestK = k; }
	}
	return bestK;
}

bool stretcher_process(Stretcher *s, const float *pcm, size_t n, FBuf *out) {
	if (!fbuf_append(&s->in, pcm, n)) return false;
	const int N = s->N, Hs = s->Hs, tol = s->tol;
	while ((size_t)((long)s->pos + tol + N) <= s->in.len) {
		long base = (long)s->pos;
		long start = base;
		if (s->prev >= 0) {
			const float *natural = s->in.data + s->prev + Hs;
			if ((size_t)(s->prev + Hs + N) <= s->in.len && base - tol >= 0) {
				const float *region = s->in.data + base - tol;
				start = base - tol + best_offset(region, natural, N, tol);
			}
		}
		const float *frame = s->in.data + start;
		for (int i = 0; i < N; i++) s->ola[i] += frame[i] * s->win[i];
		if (!fbuf_append(out, s->ola, Hs)) return false;
		memmove(s->ola, s->ola + Hs, sizeof(float) * (N - Hs));
		memset(s->ola + (N - Hs), 0, sizeof(float) * Hs);
		s->prev = start;
		s->pos += s->Ha;
		/* descarta o começo que não será mais usado */
		long drop = s->prev < (long)s->pos - tol ? s->prev : (long)s->pos - tol;
		if (drop > 4 * N) {
			fbuf_drop_front(&s->in, (size_t)drop);
			s->prev -= drop;
			s->pos -= drop;
		}
	}
	return true;
}

bool stretcher_flush(Stretcher *s, FBuf *out) {
	return fbuf_append(out, s->ola, s->Hs);
}

/* ------------------------------------------------------------------ */
/* Reamostragem linear                                                  */
/* ------------------------------------------------------------------ */

void resampler_init(Resampler *r, double factor) {
	r->factor = factor;
	fbuf_init(&r->buf);
	r->t = 0.0;
}

void resampler_free(Resampler *r) { fbuf_free(&r->buf); }

bool resampler_process(Resampler *r, const float *pcm, size_t n, FBuf *out) {
	if (!fbuf_append(&r->buf, pcm, n)) return false;
	if (r->buf.len < 2) return true;
	const double last = (double)(r->buf.len - 1);
	const float *b = r->buf.data;
	while (r->t < last) {
		size_t i = (size_t)r->t;
		float f = (float)(r->t - (double)i);
		float y = b[i] * (1.0f - f) + b[i + 1] * f;
		if (!fbuf_append(out, &y, 1)) return false;
		r->t += r->factor;
	}
	size_t drop = (size_t)r->t;
	if (drop > r->buf.len - 1) drop = r->buf.len - 1;
	if (drop) {
		fbuf_drop_front(&r->buf, drop);
		r->t -= (double)drop;
	}
	return true;
}

/* ------------------------------------------------------------------ */
/* Cadeia completa                                                      */
/* ------------------------------------------------------------------ */

bool chain_init(Chain *c, int sampleRate, double stretch, double pitch, float volume, bool trimLead) {
	memset(c, 0, sizeof(*c));
	c->sampleRate = sampleRate;
	c->volume = volume;
	c->trimLead = trimLead;
	c->started = !trimLead;
	c->silence = 0.012f;
	c->keep = sampleRate * 20 / 1000;  /* 20 ms antes da fala (não corta o início de vogais suaves) */
	if (pitch < 0.25) pitch = 0.25;
	if (stretch < 0.25) stretch = 0.25;
	/* tom p: estica no tempo por p e reamostra por p -> mesma duração, altura x p */
	double speed = stretch / pitch;
	c->useStretch = fabs(speed - 1.0) > 0.01;
	c->usePitch = fabs(pitch - 1.0) > 0.01;
	fbuf_init(&c->tmpA);
	fbuf_init(&c->tmpB);
	if (c->useStretch && !stretcher_init(&c->st, sampleRate, speed)) return false;
	if (c->usePitch) resampler_init(&c->rs, pitch);
	return true;
}

void chain_free(Chain *c) {
	if (c->useStretch) stretcher_free(&c->st);
	if (c->usePitch) resampler_free(&c->rs);
	fbuf_free(&c->tmpA);
	fbuf_free(&c->tmpB);
}

#define NORM_BLOCK 480          /* 20 ms a 24 kHz */
#define NORM_MIN_GAIN 0.5f
#define NORM_MAX_GAIN 8.0f      /* até +18 dB para vozes muito baixas */
#define NORM_SAFE_MAX_GAIN 6.0f  /* Normal 2: no máximo +15 dB */
#define SAFE_PEAK 0.90f
#define LIM_KNEE 0.70f
#define LIM_CEIL 0.98f

void chain_set_normalize(Chain *c, float target, float initLevel) {
	c->safe = target < 0.0f;
	if (c->safe) target = -target;
	c->peakEnv = 0.0f;
	c->limG = 1.0f;
	c->normTarget = target;
	c->level = initLevel > 0.0f ? initLevel : 0.0f;
	float g = 1.0f;
	if (target > 0.0f && c->level > 0.0f) {
		g = target / c->level;
		if (g < NORM_MIN_GAIN) g = NORM_MIN_GAIN;
		if (g > NORM_MAX_GAIN) g = NORM_MAX_GAIN;
		if (c->safe && g > NORM_SAFE_MAX_GAIN) g = NORM_SAFE_MAX_GAIN;
	}
	c->gain = c->gainGoal = g;
	c->accSq = 0;
	c->accN = 0;
}

float chain_level(const Chain *c) { return c->level; }

/* limitador suave: abaixo do joelho não mexe; acima, comprime sem estalar */
static inline float soft_limit(float x) {
	float a = fabsf(x);
	if (a <= LIM_KNEE) return x;
	float r = LIM_CEIL - LIM_KNEE;
	float y = LIM_KNEE + r * tanhf((a - LIM_KNEE) / r);
	return x < 0 ? -y : y;
}

/*
 * Otimização do volume: mede o nível só nos trechos com fala (blocos de 20 ms acima
 * do silêncio), faz uma média longa (~1 s) e ajusta o ganho devagar até o alvo,
 * para todas as vozes soarem com o mesmo volume, alto como as vozes do Google.
 * O ganho muda suavemente (sem "bombear") e o limitador evita distorção nos picos.
 */
static void normalize(Chain *c, float *p, size_t n) {
	for (size_t i = 0; i < n; i++) {
		float x = p[i];
		c->accSq += (double)x * x;
		float ax = fabsf(x);
		if (ax > c->blockPeak) c->blockPeak = ax;
		if (++c->accN >= NORM_BLOCK) {
			float rms = (float)sqrt(c->accSq / c->accN);
			c->accSq = 0;
			c->accN = 0;
			if (c->safe) {
				/* envelope de pico: sobe na hora, desce em ~0,7 s */
				c->peakEnv = c->blockPeak > c->peakEnv ? c->blockPeak : c->peakEnv * 0.97f;
			}
			c->blockPeak = 0.0f;
			if (rms > 0.015f) {
				if (c->level <= 0.0f) c->level = rms;
				else c->level += 0.04f * (rms - c->level);
				float g = c->normTarget / c->level;
				if (g < NORM_MIN_GAIN) g = NORM_MIN_GAIN;
				if (g > NORM_MAX_GAIN) g = NORM_MAX_GAIN;
				if (c->safe && g > NORM_SAFE_MAX_GAIN) g = NORM_SAFE_MAX_GAIN;
				c->gainGoal = g;
			}
			if (c->safe && c->peakEnv > 0.01f) {
				/* nunca pede mais ganho do que cabe sem passar de 0,90 */
				float room = SAFE_PEAK / c->peakEnv;
				if (c->gainGoal > room) c->gainGoal = room < NORM_MIN_GAIN ? NORM_MIN_GAIN : room;
			}
		}
		/* sobe devagar (~70 ms); desce rápido (~5 ms) para não estourar */
		float k = c->gainGoal < c->gain ? 0.01f : 0.0006f;
		c->gain += k * (c->gainGoal - c->gain);
		p[i] = x * c->gain;
	}
}

static bool finish(Chain *c, const float *src, size_t n, FBuf *out) {
	size_t base = out->len;
	if (!fbuf_append(out, src, n)) return false;
	float *p = out->data + base;
	if (c->normTarget > 0.0f) normalize(c, p, n);
	if (c->volume != 1.0f)
		for (size_t i = 0; i < n; i++) p[i] *= c->volume;
	if (c->safe && (c->normTarget > 0.0f || c->volume > 1.0f)) {
		/* limitador de ataque instantâneo e retorno suave: reduz o ganho todo, em vez de
		   cortar o pico, então a voz não distorce */
		for (size_t i = 0; i < n; i++) {
			float a = fabsf(p[i]) * c->limG;
			if (a > LIM_CEIL) c->limG *= LIM_CEIL / a;
			else c->limG += 0.0004f * (1.0f - c->limG);
			p[i] = soft_limit(p[i] * c->limG);
		}
	} else if (c->normTarget > 0.0f || c->volume > 1.0f)
		for (size_t i = 0; i < n; i++) p[i] = soft_limit(p[i]);
	return true;
}

bool chain_process(Chain *c, const float *pcm, size_t n, FBuf *out) {
	/* 1. corte do silêncio inicial (antes de qualquer processamento) */
	if (!c->started) {
		size_t i = 0;
		while (i < n && fabsf(pcm[i]) <= c->silence) i++;
		if (i == n) return true;  /* bloco inteiro de silêncio: descarta */
		size_t from = i > (size_t)c->keep ? i - (size_t)c->keep : 0;
		pcm += from;
		n -= from;
		c->started = true;
	}
	/* 2. velocidade e tom */
	const float *cur = pcm;
	size_t curN = n;
	if (c->useStretch) {
		fbuf_clear(&c->tmpA);
		if (!stretcher_process(&c->st, cur, curN, &c->tmpA)) return false;
		cur = c->tmpA.data;
		curN = c->tmpA.len;
	}
	if (c->usePitch && curN) {
		fbuf_clear(&c->tmpB);
		if (!resampler_process(&c->rs, cur, curN, &c->tmpB)) return false;
		cur = c->tmpB.data;
		curN = c->tmpB.len;
	}
	/* 3. volume */
	return curN ? finish(c, cur, curN, out) : true;
}

bool chain_flush(Chain *c, FBuf *out) {
	if (!c->useStretch) return true;
	fbuf_clear(&c->tmpA);
	if (!stretcher_flush(&c->st, &c->tmpA)) return false;
	const float *cur = c->tmpA.data;
	size_t curN = c->tmpA.len;
	if (c->usePitch && curN) {
		fbuf_clear(&c->tmpB);
		if (!resampler_process(&c->rs, cur, curN, &c->tmpB)) return false;
		cur = c->tmpB.data;
		curN = c->tmpB.len;
	}
	return curN ? finish(c, cur, curN, out) : true;
}

void float_to_pcm16le(const float *src, size_t n, uint8_t *dst) {
	for (size_t i = 0; i < n; i++) {
		float v = src[i];
		if (v > 1.0f) v = 1.0f;
		else if (v < -1.0f) v = -1.0f;
		int16_t s = (int16_t)lrintf(v * 32767.0f);
		dst[2 * i] = (uint8_t)(s & 0xff);
		dst[2 * i + 1] = (uint8_t)((s >> 8) & 0xff);
	}
}
