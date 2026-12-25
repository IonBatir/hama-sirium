/*
 * Minimal replacement for libcodecs' encoder.c: raw PCM and WAV only.
 * The Android bridge streams WAV, so the MP3/AAC/FLAC encoders are not needed.
 * Interface and behaviour follow libcodecs/addons/encoder.c (c) Philippe, MIT.
 */
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>

#include "encoder.h"

struct encoder_s {
	bool wav, header;
	char mimetype[64];
	uint8_t *data;
	size_t max_frames;
};

/* 44.1 kHz, 16-bit stereo, with "endless" sizes since the stream has no known length. */
static const uint8_t wave_header[44] = {
	'R','I','F','F', 0x24,0xff,0xff,0xff, 'W','A','V','E',
	'f','m','t',' ', 16,0,0,0, 1,0, 2,0, 0x44,0xac,0,0, 0x10,0xb1,2,0, 4,0, 16,0,
	'd','a','t','a', 0x00,0xff,0xff,0xff,
};

struct encoder_s* encoder_create(char* codec, uint32_t sample_rate, uint8_t channels, uint8_t sample_size,
								 size_t max_frames, size_t *icy_interval) {
	struct encoder_s* encoder = calloc(1, sizeof(struct encoder_s));
	encoder->wav = strncasecmp(codec, "pcm", 3) != 0;
	encoder->max_frames = max_frames > ENCODER_MAX_FRAMES ? max_frames : ENCODER_MAX_FRAMES;
	if (encoder->wav) strcpy(encoder->mimetype, "audio/wav");
	else snprintf(encoder->mimetype, sizeof(encoder->mimetype), "audio/L16;rate=%u;channels=2", sample_rate);
	*icy_interval = 128 * 1024;
	return encoder;
}

bool encoder_open(struct encoder_s* encoder) {
	encoder->header = encoder->wav;
	if (!encoder->data) encoder->data = malloc(encoder->max_frames * 4 + sizeof(wave_header));
	return encoder->data != NULL;
}

void encoder_close(struct encoder_s* encoder) {
	free(encoder->data);
	encoder->data = NULL;
}

void encoder_delete(struct encoder_s* encoder) {
	if (!encoder) return;
	encoder_close(encoder);
	free(encoder);
}

char* encoder_mimetype(struct encoder_s* encoder) { return encoder->mimetype; }

size_t encoder_space(struct encoder_s* encoder) { return encoder->max_frames; }

uint8_t* encoder_encode(struct encoder_s* encoder, int16_t* pcm, size_t frames, size_t* bytes) {
	*bytes = frames * 4;
	if (!encoder->wav) {
		for (size_t i = 0; i < frames * 2; i++) pcm[i] = __builtin_bswap16(pcm[i]);
		return (uint8_t*) pcm;
	}
	if (!encoder->header) return (uint8_t*) pcm;
	memcpy(encoder->data, wave_header, sizeof(wave_header));
	memcpy(encoder->data + sizeof(wave_header), pcm, *bytes);
	*bytes += sizeof(wave_header);
	encoder->header = false;
	return encoder->data;
}
