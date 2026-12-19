#pragma once
#include <stdint.h>
#include <stddef.h>
// 0x2E, command, length, payload..., inverted 8-bit sum.
static inline uint8_t head_checksum(const uint8_t *bytes, size_t count) {
    uint8_t sum = 0;
    for (size_t i = 0; i < count; ++i) sum += bytes[i];
    return (uint8_t)~sum;
}
static inline uint32_t image_crc32(const uint8_t *p, size_t size) {
    uint32_t crc = 0xffffffffu;
    while (size--) {
        crc ^= *p++;
        for (int i = 0; i < 8; ++i)
            crc = (crc >> 1) ^ ((0u - (crc & 1u)) & 0xedb88320u);
    }
    return ~crc;
}
