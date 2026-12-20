#pragma once
#include <stdint.h>
#include <stddef.h>

constexpr unsigned KEY_SLOTS = 12;
struct KeyBinding {
    uint16_t center, tolerance;
    uint8_t channel, code, repeat, reserved;
};
struct KeyConfig {
    uint16_t debounceMs, holdMs, repeatMs;
    uint8_t enabledMask, reserved;
    KeyBinding bindings[KEY_SLOTS];
};
static_assert(sizeof(KeyBinding)==8 && sizeof(KeyConfig)==104, "Flash schema changed");
inline bool knownCode(uint8_t code) {
    return code==0 || code==1 || code==2 || code==6 || code==0x23 || code==0x10;
}
inline KeyConfig defaultKeyConfig() {
    KeyConfig c{};
    c.debounceMs=15; c.holdMs=300; c.repeatMs=100; c.enabledMask=1;
    for (auto &k:c.bindings) k={0,100,1,0,0,0};
    // Preserve the actual mappings (including Seek direction) of V004/0.1.1.
    c.bindings[0]={2190,100,1,1,1,0};
    c.bindings[1]={1840,100,1,2,1,0};
    c.bindings[2]={2935,100,1,6,1,0};
    c.bindings[3]={3310,100,1,0x23,1,0};
    c.bindings[4]={2560,100,1,0x10,0,0};
    return c;
}
inline const char *validateKeyConfig(const KeyConfig &c) {
    if (c.enabledMask>3 || c.reserved || c.debounceMs<5 || c.debounceMs>150 ||
        c.holdMs<100 || c.holdMs>2000 || c.repeatMs<50 || c.repeatMs>1000)
        return "RANGE";
    for (unsigned i=0;i<KEY_SLOTS;++i) {
        const auto &a=c.bindings[i];
        if (a.channel<1 || a.channel>2 || !knownCode(a.code) || a.repeat>1 ||
            a.reserved || a.center>4095 || a.tolerance<5 || a.tolerance>500)
            return "RANGE";
        if (!a.code) continue;
        for (unsigned j=0;j<i;++j) {
            const auto &b=c.bindings[j];
            if (b.code && a.channel==b.channel) {
                int d=(int)a.center-(int)b.center;
                if (d<0) d=-d;
                if (d <= a.tolerance+b.tolerance) return "OVERLAP";
            }
        }
    }
    return nullptr;
}
inline int matchKey(const KeyConfig &c,uint16_t key1,uint16_t key2) {
    // One active key at a time; prioritize KEY1 if both wires are pressed.
    for (unsigned ch=1;ch<=2;++ch) {
        if (!(c.enabledMask & (1u<<(ch-1)))) continue;
        int adc=ch==1?key1:key2;
        for (unsigned i=0;i<KEY_SLOTS;++i) {
            const auto &k=c.bindings[i];
            int d=adc-(int)k.center;
            if (k.channel==ch && k.code && d>=-(int)k.tolerance && d<=k.tolerance)
                return (int)i;
        }
    }
    return -1;
}
inline uint16_t median3(uint16_t a,uint16_t b,uint16_t c) {
    if (a>b) {uint16_t t=a;a=b;b=t;}
    if (b>c) {uint16_t t=b;b=c;c=t;}
    return a>b?a:b;
}
enum class KeyEvent { Press, Repeat, Release };
class KeyMachine {
    int candidate=-1, active=-1;
    uint32_t candidateSince=0, pressedAt=0, lastRepeat=0;
    bool repeated=false;
public:
    template<class Emit> void reset(Emit emit) {
        if (active>=0) emit(active,KeyEvent::Release);
        candidate=active=-1; repeated=false;
    }
    template<class Emit> void poll(uint32_t now,int match,const KeyConfig &c,Emit emit) {
        if (match!=candidate) {candidate=match;candidateSince=now;}
        if (candidate!=active && now-candidateSince>=c.debounceMs) {
            if (active>=0) emit(active,KeyEvent::Release);
            active=candidate; pressedAt=lastRepeat=now; repeated=false;
            if (active>=0) emit(active,KeyEvent::Press);
        }
        if (active>=0 && active==candidate && c.bindings[active].repeat &&
            now-pressedAt>=c.holdMs && (!repeated || now-lastRepeat>=c.repeatMs)) {
            emit(active,KeyEvent::Repeat); repeated=true; lastRepeat=now;
        }
    }
};
