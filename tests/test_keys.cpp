#include <cassert>
#include <cstring>
#include <vector>
#include <utility>
#include "key_config.h"
int main() {
    KeyConfig c=defaultKeyConfig();
    assert(!validateKeyConfig(c));
    assert(matchKey(c,2190,1840)==0);
    assert(matchKey(c,4095,1840)==-1);
    assert(median3(9,3,7)==7);
    KeyMachine m;
    std::vector<std::pair<int,KeyEvent>> events;
    auto emit=[&](int i,KeyEvent e){events.emplace_back(i,e);};
    m.poll(0,0,c,emit);m.poll(14,0,c,emit);assert(events.empty());
    m.poll(15,0,c,emit);assert(events.size()==1 && events[0].second==KeyEvent::Press);
    m.poll(314,0,c,emit);assert(events.size()==1);
    m.poll(315,0,c,emit);assert(events.size()==2 && events[1].second==KeyEvent::Repeat);
    m.poll(414,0,c,emit);assert(events.size()==2);
    m.poll(415,0,c,emit);assert(events.size()==3);
    m.poll(420,-1,c,emit);m.poll(435,-1,c,emit);assert(events.size()==4 && events.back().second==KeyEvent::Release);
    // Short press is sent while held, not when released.
    m.poll(500,1,c,emit);m.poll(515,1,c,emit);assert(events.back().second==KeyEvent::Press);
    m.poll(525,-1,c,emit);m.poll(540,-1,c,emit);assert(events.back().second==KeyEvent::Release);
    c.enabledMask=3;c.bindings[5]={1840,100,2,2,1,0};
    assert(!validateKeyConfig(c));assert(matchKey(c,4095,1840)==5);
    c.bindings[6]={1900,100,2,1,1,0};assert(!strcmp(validateKeyConfig(c),"OVERLAP"));
    c.bindings[6].code=0;assert(!validateKeyConfig(c));
    // Learn/reset must release active key.
    m.poll(600,0,c,emit);m.poll(615,0,c,emit);m.reset(emit);assert(events.back().second==KeyEvent::Release);
    // Rollover-safe timer.
    m.poll(0xfffffff8u,0,c,emit);m.poll(7,0,c,emit);assert(events.back().second==KeyEvent::Press);
}
