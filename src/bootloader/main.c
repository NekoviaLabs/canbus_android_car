#include <stdint.h>
#include <stdbool.h>
#include "layout.h"
#include "codec.h"

#define REG(a) (*(volatile uint32_t *)(a))
#define RCC_APB2ENR REG(0x40021018)
#define RCC_APB1ENR REG(0x4002101c)
#define GPIOA_CRH REG(0x40010804)
#define USART_SR REG(0x40013800)
#define USART_DR REG(0x40013804)
#define USART_BRR REG(0x40013808)
#define USART_CR1 REG(0x4001380c)
#define FLASH_KEYR REG(0x40022004)
#define FLASH_SR REG(0x4002200c)
#define FLASH_CR REG(0x40022010)
#define FLASH_AR REG(0x40022014)
#define PWR_CR REG(0x40007000)
#define BKP_DR1 REG(0x40006c04)
#define DEMCR REG(0xe000edfc)
#define DWT_CTRL REG(0xe0001000)
#define DWT_CYCCNT REG(0xe0001004)
#define SCB_VTOR REG(0xe000ed08)
#define AIRCR REG(0xe000ed0c)
#define FLASH_BSY 1u
#define FLASH_ERRORS ((1u<<2)|(1u<<4))
#define FLASH_CLEAR (FLASH_ERRORS|(1u<<5))
extern uint32_t _estack,_sidata,_sdata,_edata,_sbss,_ebss;
static void main_boot(void) __attribute__((noreturn));
void Reset_Handler(void) __attribute__((noreturn));
void Reset_Handler(void) {
    for (uint32_t *p=&_sdata,*s=&_sidata;p<&_edata;) *p++=*s++;
    for (uint32_t *p=&_sbss;p<&_ebss;) *p++=0;
    main_boot();
}
static void fault(void) { for (;;) {} }
__attribute__((section(".isr_vector"),used))
const uintptr_t vectors[16] = {
    (uintptr_t)&_estack, (uintptr_t)Reset_Handler,
    (uintptr_t)fault,(uintptr_t)fault,(uintptr_t)fault,(uintptr_t)fault,
    (uintptr_t)fault,0,0,0,0,(uintptr_t)fault,(uintptr_t)fault,0,
    (uintptr_t)fault,(uintptr_t)fault
};

static void tx(const char *s) {
    while (*s) { while (!(USART_SR & (1u<<7))) {} USART_DR=(uint8_t)*s++; }
}
static void txdone(void) { while (!(USART_SR & (1u<<6))) {} }
static void line(const char *s) { tx(s); tx("\r\n"); }
static void uart_init(void) {
    // Reset system clock HSI 8 MHz, APB2 prescaler 1.
    RCC_APB2ENR |= (1u<<2)|(1u<<14);
    GPIOA_CRH = (GPIOA_CRH & ~0xff0u) | 0x4b0u; // PA9 AF PP, PA10 floating
    USART_BRR = 69; // 8 MHz / 115200
    USART_CR1 = (1u<<13)|(1u<<3)|(1u<<2);
}
static bool flash_wait(void) {
    while (FLASH_SR & FLASH_BSY) {}
    bool ok=!(FLASH_SR & FLASH_ERRORS);
    FLASH_SR=FLASH_CLEAR;
    return ok;
}
static bool unlock(void) {
    if (FLASH_CR & (1u<<7)) { FLASH_KEYR=0x45670123; FLASH_KEYR=0xcdef89ab; }
    FLASH_SR=FLASH_CLEAR;
    return !(FLASH_CR & (1u<<7));
}
static void lock(void) { FLASH_CR=1u<<7; }
static bool erase_page(uint32_t address) {
    if (address < APP_START || address > META_START || address % PAGE_BYTES) return false;
    if (!flash_wait()) return false;
    FLASH_CR=1u<<1; FLASH_AR=address; FLASH_CR|=1u<<6;
    bool ok=flash_wait(); FLASH_CR=0;
    return ok;
}
static bool program_half(uint32_t address,uint16_t value) {
    if (address<APP_START || address>=META_START+PAGE_BYTES || address%2) return false;
    volatile uint16_t *p=(volatile uint16_t *)address;
    if (value==0xffffu) return *p==value;
    if (!flash_wait()) return false;
    FLASH_CR=1u; *p=value;
    bool ok=flash_wait(); FLASH_CR=0;
    return ok && *p==value;
}
static bool program_word(uint32_t address,uint32_t value) {
    return program_half(address,(uint16_t)value) && program_half(address+2,(uint16_t)(value>>16));
}
static bool vector_ok(uint32_t size) {
    if (size<8 || size>APP_CAPACITY) return false;
    uint32_t sp=REG(APP_START), pc=REG(APP_START+4);
    return sp>SRAM_START && sp<=SRAM_END && !(sp&7) && (pc&1) &&
        (pc&~1u)>=APP_START && (pc&~1u)<APP_START+size;
}
static bool app_ok(void) {
    uint32_t size=REG(META_START+4);
    return REG(META_START)==IMAGE_MAGIC && vector_ok(size) &&
        image_crc32((const uint8_t *)APP_START,size)==REG(META_START+8);
}
__attribute__((naked,noreturn))
static void branch_app(uint32_t sp __attribute__((unused)), uint32_t pc __attribute__((unused))) {
    __asm volatile("msr msp,r0\n bx r1");
}
static void start_app(void) __attribute__((noreturn));
static void start_app(void) {
    txdone();
    USART_CR1=0;
    RCC_APB2ENR &= ~(1u<<14);
    GPIOA_CRH=(GPIOA_CRH&~0xff0u)|0x440u;
    DWT_CTRL=0; DEMCR &= ~(1u<<24);
    SCB_VTOR=APP_START;
    __asm volatile("dsb\n isb");
    branch_app(REG(APP_START),REG(APP_START+4));
}
static int hexval(char c) {
    if (c>='0'&&c<='9') return c-'0';
    if (c>='A'&&c<='F') return c-'A'+10;
    if (c>='a'&&c<='f') return c-'a'+10;
    return -1;
}
static bool parse_hex(char **p,uint32_t *v) {
    unsigned n=0; *v=0; int d;
    while ((d=hexval(**p))>=0) {
        if (++n>8) return false;
        *v=(*v<<4)|(unsigned)d; ++*p;
    }
    return n!=0;
}
static bool exact(const char *p,const char *s) {
    while (*s && *p==*s) { ++p; ++s; }
    return !*s && !*p;
}
static bool prefix(char **p,const char *s) {
    char *a=*p;
    while (*s) if (*a++!=*s++) return false;
    *p=a; return true;
}
static uint32_t expected_size, expected_crc, written;
static bool updating;
static void command(char *p) {
    if (exact(p,"HELLO")) { line("BOOT F103C8 1"); return; }
    if (exact(p,"INFO")) { line(app_ok()?"BOOT VALID":"BOOT RECOVERY"); return; }
    if (prefix(&p,"BEGIN F103C8 ")) {
        uint32_t size,crc;
        if (!parse_hex(&p,&size) || *p++!=' ' || !parse_hex(&p,&crc) ||
                *p || size<8 || size>APP_CAPACITY) { line("ERR BEGIN"); return; }
        updating=false;
        if (!unlock()) { line("ERR FLASH"); return; }
        // Invalidate metadata FIRST. Interrupted update stays in recovery.
        bool ok=erase_page(META_START);
        for (uint32_t addr=APP_START;ok && addr<APP_START+size;addr+=PAGE_BYTES)
            ok=erase_page(addr);
        lock();
        if (!ok) { line("ERR ERASE"); return; }
        written=0; expected_size=size; expected_crc=crc; updating=true;
        line("OK"); return;
    }
    if (prefix(&p,"DATA ")) {
        uint32_t offset;
        if (!updating || !parse_hex(&p,&offset) || *p++!=' ' || offset!=written || offset%2) {
            line("ERR OFFSET"); return;
        }
        uint8_t bytes[128]; unsigned count=0;
        while (*p) {
            int a=hexval(*p++); if (a<0 || !*p || count==sizeof(bytes)) { line("ERR DATA"); return; }
            int b=hexval(*p++); if (b<0) { line("ERR DATA"); return; }
            bytes[count++]=(uint8_t)((a<<4)|b);
        }
        if (!count || count>expected_size-written || ((count&1) && count!=expected_size-written)) {
            line("ERR SIZE"); return;
        }
        if (!unlock()) { updating=false; line("ERR FLASH"); return; }
        bool ok=true;
        for (unsigned i=0;i<count && ok;i+=2) {
            uint16_t value=bytes[i] | ((uint16_t)(i+1<count?bytes[i+1]:0xff)<<8);
            ok=program_half(APP_START+written+i,value);
        }
        lock();
        if (!ok) { updating=false; line("ERR WRITE"); return; }
        written+=count; line("OK"); return;
    }
    if (exact(p,"END")) {
        if (!updating || written!=expected_size || !vector_ok(expected_size) ||
             image_crc32((const uint8_t *)APP_START,written)!=expected_crc) {
            updating=false; line("ERR VERIFY"); return;
        }
        updating=false;
        if (!unlock()) { line("ERR FLASH"); return; }
        bool ok=program_word(META_START+4,expected_size) &&
            program_word(META_START+8,expected_crc) &&
            program_word(META_START,IMAGE_MAGIC);
        lock();
        line(ok && app_ok()?"OK":"ERR META"); return;
    }
    if (exact(p,"RUN")) {
        if (!app_ok()) { line("ERR INVALID"); return; }
        line("OK"); txdone();
        __asm volatile("dsb");
        AIRCR=0x05fa0004; for (;;) {}
    }
    line("ERR COMMAND");
}
static void main_boot(void) {
    uart_init();
    RCC_APB1ENR |= (1u<<27)|(1u<<28);
    PWR_CR |= 1u<<8;
    bool force=BKP_DR1==BOOT_REQUEST;
    BKP_DR1=0; PWR_CR &= ~(1u<<8);
    DEMCR|=1u<<24; DWT_CYCCNT=0; DWT_CTRL|=1;
    bool stay=force || !app_ok();
    uint32_t start=DWT_CYCCNT;
    static char buffer[290];
    unsigned n=0; bool overflow=false;
    line("READY BOOT F103C8 1");
    for (;;) {
        if (!stay && (uint32_t)(DWT_CYCCNT-start)>=16000000u) start_app();
        uint32_t sr=USART_SR;
        if (!(sr&0x2fu)) continue;
        char c=(char)USART_DR;
        if (sr&0x0fu) { overflow=true; continue; }
        if (c=='\r') continue;
        if (c=='\n') {
            if (!overflow) {
                buffer[n]=0;
                // Only HELLO can keep a valid app in boot.
                char *p=buffer;
                if ((exact(p,"HELLO"))) stay=true;
                if (stay) command(buffer);
                else line("ERR SEND_HELLO");
            } else line("ERR LENGTH");
            n=0; overflow=false;
        } else if (c<32 || c>126 || n>=sizeof(buffer)-1) overflow=true;
        else if (!overflow) buffer[n++]=c;
    }
}
