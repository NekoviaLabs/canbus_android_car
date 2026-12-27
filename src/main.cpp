#include <Arduino.h>
#include <stm32f1xx_hal_can.h>
#include "layout.h"
#include "codec.h"
#include "key_config.h"
#include "key_store.h"
#include "target_profile.h"
#define FW_VERSION "0.3.3"
static const volatile NekoviaProfileIdentity targetIdentity={NEKOVIA_PROFILE_MAGIC,NEKOVIA_PROFILE_ID};

static CAN_HandleTypeDef canHandle;
static bool canReady;



static uint32_t framesReceived, framesShort, rxHeadBytes;
static char usbLine[96];
static unsigned usbLen;
static bool usbOverflow;

// CAN and analog translation from LANDROVERCanV004, no CAN transmission.
static void sendFrame(uint8_t *frame) {
    size_t n = frame[2] + 3;
    frame[n] = head_checksum(frame + 1, n - 1);
    Serial2.write(frame, n + 1);
}
static void key(uint8_t code, uint8_t state) {
    uint8_t frame[] = {0x2e,0x20,2,code,state,0};
    sendFrame(frame);
}

static int fil3=1;
static byte pv[3]={0,0,0};
static byte canButton[6]={0x2e,0x20,2,0,0,0};
static byte externalTemp[12]={0x2e,0x29,8};
static void ledON(){digitalWrite(PC13,LOW);}
static void ledOFF(){digitalWrite(PC13,HIGH);}
static void crc_send(byte *p){sendFrame(p);}
static void handleCan(uint32_t id,const uint8_t *d,uint32_t n){
    (void)n;
    switch (id) {
      case 0x4AC: ledON();

        if ((d[1])!=0){
          pv[1]=(d[1]);
          pv[2]=(d[1])+0x10;
          
        }else if ((d[5])!=0){
          pv[1]=(d[5]);
          pv[2]=(d[5])+0x11;

        }else if ((d[4])!=0){
          pv[1]=(d[4]);
          pv[2]=(d[4])+0x12;

        }else if ((d[3])!=0){
          pv[1]=(d[3]);
          pv[2]=(d[3])+0x16;

        }else if ((d[2])!=0){
          pv[1]=(d[2]);
          pv[2]=(d[2])+0x17;
          
        }else if ((d[0])!=0){
          pv[1]=(d[0]);
          pv[2]=(d[0])+0x18;

        }else if ((d[6])!=0){
          pv[1]=(d[6]);
          pv[2]=(d[6])+0x28;
          
        }else{
          pv[1]=0x00;
            if (fil3!=1){
            canButton[3] = 0;
            canButton[4] = 0;
            crc_send(canButton);
            ledOFF();
            fil3=1;}break;
        }
        switch (pv[1]){
        case 0x01:
          canButton[3] = pv[2];
          canButton[4] = (0x10);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x02:
          canButton[3] = pv[2]-0x01;
          canButton[4] = (0x20);
           crc_send(canButton);
          canButton[4] = (0x30);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

         case 0x04:
          canButton[3] = pv[2];
          canButton[4] = (0x10);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x08:
          canButton[3] = pv[2]-0x04;
          canButton[4] = (0x20);
           crc_send(canButton);
          canButton[4] = (0x30);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x10:
          canButton[3] = pv[2];
          canButton[4] = (0x10);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x20:
          canButton[3] = pv[2]-0x10;
          canButton[4] = (0x20);
           crc_send(canButton);
          canButton[4] = (0x30);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

         case 0x40:
          canButton[3] = pv[2];
          canButton[4] = (0x10);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x80:
          canButton[3] = pv[2]-0x40;
          canButton[4] = (0x20);
            crc_send(canButton);
          canButton[4] = (0x30);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

 /*       case 0x00:
            if (fil3!=1){
            canButton[3] = 0;
            canButton[4] = 0;
            crc_send(canButton);
            ledOFF();
            fil3=1;}break;*/}break;

      case 0x3c8: ledON();
       switch (d[1]){
        case 0x10:
        if (d[3] == 0x80){
          canButton[3] = (0x01);
          canButton[4] = (0x01);
          crc_send(canButton);
          fil3=3;
          ledOFF();}
          
          if (d[3] == 0x7e){
          canButton[3] = (0x02);
          canButton[4] = (0x01);
          crc_send(canButton);
          fil3=3;
          ledOFF();}
          break;
        
        case 0x00:
            if (fil3!=1){
            canButton[3] = 0;
            canButton[4] = 0;
            crc_send(canButton);
            ledOFF();
            fil3=1;}break;

             }break;
        switch (d[5]){
        case 0x01:
          canButton[3] = (d[5])+0x10;
          canButton[4] = (0x10);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x02:
          canButton[3] = (d[5])+0x10;
          canButton[4] = (0x20);
           crc_send(canButton);
          canButton[4] = (0x30);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

         case 0x04:
          canButton[3] = (d[5])+0x10;
          canButton[4] = (0x10);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x08:
          canButton[3] = (d[5])+0x10;
          canButton[4] = (0x20);
           crc_send(canButton);
          canButton[4] = (0x30);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x10:
          canButton[3] = (d[5])+0x10;
          canButton[4] = (0x10);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x20:
          canButton[3] = (d[5])+0x10;
          canButton[4] = (0x20);
           crc_send(canButton);
          canButton[4] = (0x30);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

         case 0x40:
          canButton[3] = (d[5])+0x10;
          canButton[4] = (0x10);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x80:
          canButton[3] = (d[5])+0x10;
          canButton[4] = (0x20);
           crc_send(canButton);
          canButton[4] = (0x30);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x00:
            if (fil3!=1){
            canButton[3] = 0;
            canButton[4] = 0;
            crc_send(canButton);
            ledOFF();
            fil3=1;}break;}break;

        case 0x558: ledON(); //Внешняя температура
      if (externalTemp[8]!=((d[2]) - 40)){
        externalTemp[8] = ((d[2]) - 40);
        crc_send(externalTemp);
        ledOFF();} break;
            
    }


}
static bool initCan() {
    __HAL_RCC_AFIO_CLK_ENABLE();
    __HAL_RCC_GPIOB_CLK_ENABLE();
    __HAL_RCC_CAN1_CLK_ENABLE();
    __HAL_AFIO_REMAP_CAN1_2();
    GPIO_InitTypeDef gpio{};
    gpio.Pin = GPIO_PIN_8;
    gpio.Mode = GPIO_MODE_INPUT; gpio.Pull = GPIO_PULLUP;
    HAL_GPIO_Init(GPIOB, &gpio);
    gpio.Pin = GPIO_PIN_9; gpio.Mode = GPIO_MODE_AF_PP;
    gpio.Speed = GPIO_SPEED_FREQ_HIGH; gpio.Pull = GPIO_NOPULL;
    HAL_GPIO_Init(GPIOB, &gpio);
    uint32_t pclk = HAL_RCC_GetPCLK1Freq();
    if (pclk % (125000u * 16u)) return false;
    canHandle.Instance = CAN1;
    canHandle.Init.Prescaler = pclk / (125000u * 16u);
    canHandle.Init.Mode = CAN_MODE_NORMAL; // legacy bench only
    canHandle.Init.SyncJumpWidth = CAN_SJW_1TQ;
    canHandle.Init.TimeSeg1 = CAN_BS1_13TQ;
    canHandle.Init.TimeSeg2 = CAN_BS2_2TQ;
    canHandle.Init.AutoBusOff = ENABLE;
    canHandle.Init.AutoRetransmission = DISABLE;
    if (HAL_CAN_Init(&canHandle) != HAL_OK) return false;
    CAN_FilterTypeDef filter{};
    filter.FilterBank = 0;
    filter.FilterMode = CAN_FILTERMODE_IDMASK;
    filter.FilterScale = CAN_FILTERSCALE_32BIT;
    filter.FilterFIFOAssignment = CAN_RX_FIFO0;
    filter.FilterActivation = ENABLE;
    filter.SlaveStartFilterBank = 14;
    static const uint16_t ids[] = {0x4ac,0x3c8,0x558};
    filter.FilterMaskIdHigh = 0xffe0;
    filter.FilterMaskIdLow = 0x0006; // standard data frames only
    for (unsigned i=0; i<sizeof(ids)/sizeof(*ids); ++i) {
        filter.FilterBank=i; filter.FilterIdHigh=ids[i]<<5;
        if (HAL_CAN_ConfigFilter(&canHandle, &filter) != HAL_OK) return false;
    }
    return HAL_CAN_Start(&canHandle) == HAL_OK;
}
static void pollCan() {
    if (!canReady) return;
    for (unsigned i=0; i<8 && HAL_CAN_GetRxFifoFillLevel(&canHandle,CAN_RX_FIFO0); ++i) {
        CAN_RxHeaderTypeDef h{};
        uint8_t data[8]{};
        if (HAL_CAN_GetRxMessage(&canHandle,CAN_RX_FIFO0,&h,data) != HAL_OK) break;
        ++framesReceived;
        if (h.IDE == CAN_ID_STD && h.RTR == CAN_RTR_DATA && h.DLC <= 8)
            handleCan(h.StdId,data,h.DLC);
    }
}
static KeyConfig cfg, staged;
static KeyMachine keyMachine;
static bool learning, editActive;
static uint32_t learnActivity, lastSample;
static uint16_t adc[2], history[2][3];
static unsigned samplePos;
static bool adcReady;
static void analogEmit(int index,KeyEvent event) {
    if (event==KeyEvent::Release) { key(0,0); return; }
    uint8_t code=cfg.bindings[index].code;
    key(code,1);
    // Original held Next protocol. Volume uses immediate press and repeat.
    if (event==KeyEvent::Repeat && code==0x23) {key(code,0x10);key(code,0x20);}
}
static void leaveLearn() {
    keyMachine.reset(analogEmit);
    learning=false; editActive=false;
}
static void startLearn() {
    keyMachine.reset(analogEmit);
    learning=true; learnActivity=millis();
}
static void pollAnalog() {
    uint32_t now=millis();
    if ((learning || editActive) && now-learnActivity>=60000u) leaveLearn();
    if (now-lastSample<5) return;
    lastSample=now;
    // The resistor inputs are high impedance; discard a conversion after switching channel.
    (void)analogRead(PB1); uint16_t a=analogRead(PB1);
    (void)analogRead(PB0); uint16_t b=analogRead(PB0);
    if (!adcReady) {
        for (unsigned i=0;i<3;++i) {history[0][i]=a;history[1][i]=b;}
        adcReady=true;
    }
    history[0][samplePos]=a; history[1][samplePos]=b; samplePos=(samplePos+1)%3;
    adc[0]=median3(history[0][0],history[0][1],history[0][2]);
    adc[1]=median3(history[1][0],history[1][1],history[1][2]);
    if (!learning) keyMachine.poll(now,matchKey(cfg,adc[0],adc[1]),cfg,analogEmit);
}
static bool parseNumbers(const char *p,uint16_t *out,unsigned count) {
    for (unsigned i=0;i<count;++i) {
        if (*p<'0'||*p>'9') return false;
        uint32_t v=0;
        do {
            v=v*10+(*p++-'0'); if (v>65535) return false;
        } while (*p>='0'&&*p<='9');
        out[i]=(uint16_t)v;
        if (i+1<count && *p++!=' ') return false;
    }
    return *p==0;
}
static void printConfig() {
    Serial1.print("CFG 1 "); Serial1.print(cfg.enabledMask); Serial1.print(' ');
    Serial1.print(cfg.debounceMs); Serial1.print(' '); Serial1.print(cfg.holdMs);
    Serial1.print(' '); Serial1.println(cfg.repeatMs);
    for (unsigned i=0;i<KEY_SLOTS;++i) {
        const auto &k=cfg.bindings[i];
        Serial1.print("KEY "); Serial1.print(i); Serial1.print(' ');
        Serial1.print(k.channel); Serial1.print(' '); Serial1.print(k.code); Serial1.print(' ');
        Serial1.print(k.center); Serial1.print(' '); Serial1.print(k.tolerance); Serial1.print(' ');
        Serial1.println(k.repeat);
    }
    Serial1.println("OK GET");
}
static void handleKeyCommand(const char *line) {
    if (!strcmp(line,"KEY GET")) {printConfig();return;}
    if (!strcmp(line,"KEY ADC")) {
        if (learning || editActive) learnActivity=millis();
        Serial1.print("ADC ");Serial1.print(adc[0]);Serial1.print(' ');Serial1.println(adc[1]);return;
    }
    if (!strcmp(line,"KEY LEARN 1")) {startLearn();Serial1.println("OK");return;}
    if (!strcmp(line,"KEY LEARN 0") || !strcmp(line,"KEY CANCEL")) {
        leaveLearn();Serial1.println("OK");return;
    }
    if (!strcmp(line,"KEY BEGIN")) {
        staged=cfg; editActive=true; startLearn();Serial1.println("OK");return;
    }
    if (!editActive) {Serial1.println("ERR KEY BEGIN");return;}
    learnActivity=millis();
    uint16_t v[6];
    if (!strncmp(line,"KEY GLOBAL ",11) && parseNumbers(line+11,v,4)) {
        if (v[0]>3 || v[1]<5 || v[1]>150 || v[2]<100 || v[2]>2000 || v[3]<50 || v[3]>1000) {
            Serial1.println("ERR KEY RANGE");return;
        }
        staged.enabledMask=v[0];staged.debounceMs=v[1];staged.holdMs=v[2];staged.repeatMs=v[3];
        Serial1.println("OK");return;
    }
    if (!strncmp(line,"KEY SET ",8) && parseNumbers(line+8,v,6)) {
        if (v[0]>=KEY_SLOTS || v[1]<1 || v[1]>2 || v[2]>255 || !knownCode(v[2]) ||
            v[3]>4095 || v[4]<5 || v[4]>500 || v[5]>1) {Serial1.println("ERR KEY RANGE");return;}
        staged.bindings[v[0]]={v[3],v[4],(uint8_t)v[1],(uint8_t)v[2],(uint8_t)v[5],0};
        Serial1.println("OK");return;
    }
    if (!strcmp(line,"KEY SAVE")) {
        const char *error=validateKeyConfig(staged);
        if (error) {Serial1.print("ERR KEY ");Serial1.println(error);return;}
        if (!saveKeyConfig(staged)) {Serial1.println("ERR KEY FLASH");return;}
        leaveLearn(); cfg=staged; Serial1.println("OK SAVE");return;
    }
    Serial1.println("ERR KEY COMMAND");
}
static void requestBoot() {
    leaveLearn();
    // Stop all application-side bus processing before resetting.
    if (canReady) HAL_CAN_Stop(&canHandle);
    Serial1.println("OK RESET"); Serial1.flush(); Serial2.flush();
    __HAL_RCC_PWR_CLK_ENABLE(); __HAL_RCC_BKP_CLK_ENABLE();
    PWR->CR |= PWR_CR_DBP;
    BKP->DR1 = BOOT_REQUEST;
    __DSB(); NVIC_SystemReset();
}
static void handleUsb(const char *line) {
    if (!strcmp(line,"HELLO") || !strcmp(line,"INFO"))
        Serial1.println("APP F103C8 " FW_VERSION);
    else if (!strcmp(line,"TARGET")) { Serial1.print("TARGET F103C8 "); Serial1.println(targetIdentity.profile, HEX); }
    else if (!strcmp(line,"BOOT F103C8")) requestBoot();
    else if (!strncmp(line,"KEY ",4)) handleKeyCommand(line);
    else if (!strcmp(line,"STATUS")) {
        Serial1.print("CAN "); Serial1.print(canReady ? "NORMAL" : "ERROR");
        Serial1.print(" RX="); Serial1.print(framesReceived);
        Serial1.print(" SHORT="); Serial1.print(framesShort);
        Serial1.print(" ADC="); Serial1.print(adc[0]);
        Serial1.print(" ADC2="); Serial1.print(adc[1]);
        Serial1.print(" HU_RX_BYTES="); Serial1.println(rxHeadBytes);
    } else Serial1.println("ERR COMMAND");
}
static void pollUsb() {
    for (unsigned i=0; i<64 && Serial1.available(); ++i) {
        char c=Serial1.read();
        if (c=='\r') continue;
        if (c=='\n') {
            if (!usbOverflow) { usbLine[usbLen]=0; handleUsb(usbLine); }
            else Serial1.println("ERR LENGTH");
            usbOverflow=false; usbLen=0;
        } else if (c < 32 || c > 126 || usbLen>=sizeof(usbLine)-1) usbOverflow=true;
        else if (!usbOverflow) usbLine[usbLen++]=c;
    }
}
void setup() {
    SCB->VTOR = APP_START;
    pinMode(PC13,OUTPUT); digitalWrite(PC13,HIGH);
    pinMode(PB1,INPUT_ANALOG); pinMode(PB0,INPUT_ANALOG); analogReadResolution(12);
    loadKeyConfig(cfg);
    Serial1.setRx(PA10); Serial1.setTx(PA9); Serial1.begin(UPDATE_BAUD);
    Serial2.setRx(PA3); Serial2.setTx(PA2); Serial2.begin(38400);
    canReady=initCan();
    digitalWrite(PC13,canReady ? LOW : HIGH);
    Serial1.println("READY APP F103C8 " FW_VERSION);
}
void loop() {
    pollUsb(); pollCan();
    // Receive-only count; do not interpret unknown head unit commands.
    for (unsigned i=0; i<32 && Serial2.available(); ++i) { Serial2.read(); ++rxHeadBytes; }
}
