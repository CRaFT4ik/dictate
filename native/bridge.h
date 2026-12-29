#pragma once
#include <stddef.h>

void *dictate_open(const char *asr, const char *vad, const char *lang);
const char *dictate_decode(void *decoder, const float *pcm, size_t count);
void dictate_close(void *decoder);
