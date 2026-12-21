#pragma once
#include <stdint.h>
#include <stddef.h>
// Stable compatibility identifier of the exact board + vehicle protocol profile.
// New vehicle/profile builds must allocate a different ID in docs/update.md.
#ifndef NEKOVIA_PROFILE_ID
#define NEKOVIA_PROFILE_ID 0x4C520001u
#endif
#define NEKOVIA_PROFILE_MAGIC {'N','E','K','P','R','F','2','!'}
typedef struct { uint8_t magic[8]; uint32_t profile; } NekoviaProfileIdentity;
