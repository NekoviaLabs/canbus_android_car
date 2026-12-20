#include <Arduino.h>
#include <string.h>
#include <stm32f1xx_hal_flash.h>
#include <stm32f1xx_hal_flash_ex.h>
#include "key_store.h"
#include "layout.h"
#include "codec.h"
namespace {
constexpr uint32_t PAGE0=0x0800F400u, PAGE1=0x0800F800u;
constexpr uint32_t MAGIC=0x4B455931u; // KEY1, schema 1
struct Payload { uint32_t sequence; KeyConfig config; };
struct Record { uint32_t magic, crc; Payload payload; };
static_assert(sizeof(Record)==116 && PAGE1+PAGE_BYTES==META_START, "Flash layout mismatch");
const Record &record(uint32_t address) { return *reinterpret_cast<const Record *>(address); }
uint32_t checksum(const Payload &p) {
    return image_crc32(reinterpret_cast<const uint8_t *>(&p),sizeof(p));
}
bool valid(const Record &r) {
    return r.magic==MAGIC && r.crc==checksum(r.payload) && !validateKeyConfig(r.payload.config);
}
uint32_t newest() {
    bool a=valid(record(PAGE0)), b=valid(record(PAGE1));
    if (!a) return b?PAGE1:0;
    if (!b) return PAGE0;
    return (int32_t)(record(PAGE1).payload.sequence-record(PAGE0).payload.sequence)>0?PAGE1:PAGE0;
}
bool halfword(uint32_t addr,uint16_t value) {
    if (value==0xffff) return *reinterpret_cast<volatile uint16_t*>(addr)==value;
    return HAL_FLASH_Program(FLASH_TYPEPROGRAM_HALFWORD,addr,value)==HAL_OK &&
           *reinterpret_cast<volatile uint16_t*>(addr)==value;
}
}
bool loadKeyConfig(KeyConfig &c) {
    uint32_t p=newest();
    c=p?record(p).payload.config:defaultKeyConfig();
    return p!=0;
}
bool saveKeyConfig(const KeyConfig &c) {
    if (validateKeyConfig(c)) return false;
    uint32_t old=newest();
    if (old && memcmp(&record(old).payload.config,&c,sizeof(c))==0) return true;
    uint32_t target=old==PAGE0?PAGE1:PAGE0;
    Record r{}; r.magic=MAGIC; r.payload.sequence=old?record(old).payload.sequence+1u:1u;
    r.payload.config=c; r.crc=checksum(r.payload);
    if (HAL_FLASH_Unlock()!=HAL_OK) return false;
    FLASH_EraseInitTypeDef erase{};
    erase.TypeErase=FLASH_TYPEERASE_PAGES; erase.PageAddress=target; erase.NbPages=1;
    uint32_t error=0;
    bool ok=HAL_FLASHEx_Erase(&erase,&error)==HAL_OK;
    const auto *bytes=reinterpret_cast<const uint8_t*>(&r);
    // Write everything except magic first; the old page remains valid.
    for (unsigned i=4;ok && i<sizeof(r);i+=2)
        ok=halfword(target+i,(uint16_t)bytes[i]|((uint16_t)bytes[i+1]<<8));
    for (unsigned i=0;ok && i<4;i+=2)
        ok=halfword(target+i,(uint16_t)bytes[i]|((uint16_t)bytes[i+1]<<8));
    HAL_FLASH_Lock();
    return ok && valid(record(target)) && record(target).payload.sequence==r.payload.sequence;
}
