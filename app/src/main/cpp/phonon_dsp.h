/*
 * Phonon PT Android - processamento de áudio em C.
 *
 * - Stretcher: muda a velocidade sem mudar o tom (WSOLA), em streaming.
 * - Resampler: reamostragem linear; junto com o Stretcher muda só o tom.
 * - Chain: velocidade + tom + volume + corte de silêncio + saída em 16 bits.
 *
 * Tudo em float, sem alocações por amostra; buffers crescem e são reaproveitados.
 * Mesmo algoritmo do add-on do NVDA, portado do Python (numpy) para C.
 */
#ifndef PHONON_DSP_H
#define PHONON_DSP_H

#include <stddef.h>
#include <stdint.h>
#include <stdbool.h>

typedef struct {
	float *data;
	size_t len;
	size_t cap;
} FBuf;

void fbuf_init(FBuf *b);
void fbuf_free(FBuf *b);
bool fbuf_append(FBuf *b, const float *src, size_t n);
void fbuf_drop_front(FBuf *b, size_t n);
void fbuf_clear(FBuf *b);

typedef struct {
	int N, Hs, tol;
	double Ha;
	float *win;
	FBuf in;
	double pos;
	long prev;      /* -1 = nenhuma janela ainda */
	float *ola;     /* acumulador de sobreposição, tamanho N */
	float *corrTmp;
} Stretcher;

bool stretcher_init(Stretcher *s, int sampleRate, double speed);
void stretcher_free(Stretcher *s);
/* processa n amostras; acrescenta a saída em out */
bool stretcher_process(Stretcher *s, const float *pcm, size_t n, FBuf *out);
bool stretcher_flush(Stretcher *s, FBuf *out);

typedef struct {
	double factor;
	FBuf buf;
	double t;
} Resampler;

void resampler_init(Resampler *r, double factor);
void resampler_free(Resampler *r);
bool resampler_process(Resampler *r, const float *pcm, size_t n, FBuf *out);

typedef struct {
	int sampleRate;
	bool useStretch, usePitch;
	Stretcher st;
	Resampler rs;
	float volume;
	bool trimLead;          /* corta silêncio antes da primeira sílaba */
	bool started;
	float silence;          /* amplitude considerada silêncio */
	int keep;               /* amostras mantidas antes da fala */
	FBuf tmpA, tmpB;
	/* otimização do volume (normalização de loudness); target 0 = desligada */
	float normTarget;       /* RMS desejado nos trechos com fala */
	float level;            /* nível de fala medido (RMS, média longa) */
	float gain, gainGoal;   /* ganho atual (suavizado) e ganho desejado */
	double accSq;
	int accN;
	bool safe;              /* Normal 2: ganho limitado pelo pico + limitador sem distorção */
	float blockPeak;        /* pico do bloco atual */
	float peakEnv;          /* envelope de pico da fala (modo seguro) */
	float limG;             /* ganho do limitador (modo seguro) */
} Chain;

bool chain_init(Chain *c, int sampleRate, double stretch, double pitch, float volume, bool trimLead);
/* liga a otimização do volume; initLevel = nível já conhecido da voz (0 = desconhecido) */
void chain_set_normalize(Chain *c, float target, float initLevel);
/* nível medido até agora (para a próxima frase já começar no volume certo) */
float chain_level(const Chain *c);
void chain_free(Chain *c);
/* entrada float [-1,1]; saída float processada (acrescentada em out) */
bool chain_process(Chain *c, const float *pcm, size_t n, FBuf *out);
bool chain_flush(Chain *c, FBuf *out);

/* float -> PCM 16 bits little-endian */
void float_to_pcm16le(const float *src, size_t n, uint8_t *dst);

#endif
