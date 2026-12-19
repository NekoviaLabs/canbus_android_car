#include <assert.h>
#include "codec.h"
int main(void) {
    const uint8_t sample[] = "123456789";
    const uint8_t key[] = {0x20,0x02,0x01,0x01};
    assert(image_crc32(sample,9)==0xcbf43926u);
    assert(head_checksum(key,4)==0xdbu);
    assert(image_crc32(sample,0)==0);
    return 0;
}
