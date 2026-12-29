#pragma once
#include <stddef.h>

void *dictate_open(const char *asr, const char *vad, const char *lang);
int dictate_add_language(void *decoder, const char *lid, const char *asr, const char *lang);
int dictate_detect(void *decoder, const float *pcm, size_t count);
const char *dictate_decode(void *decoder, const float *pcm, size_t count);
void dictate_close(void *decoder);
