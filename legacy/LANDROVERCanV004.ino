#include <HardwareCAN.h>
#include "GyverButton.h"
//#define T_button 100
//uint32_t timer = 0;
HardwareCAN canBus(CAN1_BASE);
CanMsg *r_msg;
CAN_STATUS Stat;


void ledON() {
  digitalWrite(PC13, 0);
}
void ledOFF() {
  digitalWrite(PC13, 1);
}
//short int angle;
int fil=1;
int fil2=1;
int fil3=1;

byte canButton[6] = {0x2E, 0x20, 0x02, 0x00, 0x00, 0x00}; //0х2Е - стартовый, 0х20 - байт кнопок управления, 0х02 - количество байт с данными
byte externalTemp[12] = {0x2E, 0x29, 0x08, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00};
byte pv[2]= {0x00, 0x00};


//нажатие кнопок на руле
//--------------------------------------W_button_Analog--------------------------------------------------------------------
int Volup   = 2190; //
int Voldwn  = 1840;  // 
int Seekup  = 2935; //
int Seekdwn = 3310; //
int Mode    = 2560; //
int stat    = 3720; //

int deltaww = 100;
int statusW;

GButton bvolup   (5, LOW_PULL, NORM_OPEN);
GButton bvoldwn  (5, LOW_PULL, NORM_OPEN);
GButton bseekup  (5, LOW_PULL, NORM_OPEN);
GButton bseekdwn (5, LOW_PULL, NORM_OPEN);
GButton bmode    (5, LOW_PULL, NORM_OPEN);
GButton bstat    (5, LOW_PULL, NORM_OPEN);

void Well_button () {

statusW = analogRead(PB1);
//Serial.println(statusW);

// опрос состояния кнопок
 bvolup.tick   ((Volup-deltaww < statusW) && (statusW < Volup+deltaww));   
 bvoldwn.tick  ((Voldwn-deltaww < statusW) && (statusW < Voldwn+deltaww)); 
 bseekdwn.tick ((Seekup-deltaww < statusW) && (statusW < Seekup + deltaww));  
 bseekup.tick  ((Seekdwn-deltaww < statusW) && (statusW < Seekdwn + deltaww)); 
 bmode.tick    ((Mode - deltaww < statusW) && (statusW < Mode + deltaww));
 bstat.tick    ((Mode - deltaww < statusW) && (statusW < Mode + deltaww));

        if (fil2==3){
        if (bvoldwn.isHold()){
        Serial1.println   ("VOL --"); 
        canButton[3] = (0x00);
        canButton[4] = (0x00);
        crc_send(canButton);
        delay(50);
        fil2=1;
        }}  
          
        if (bvoldwn.isClick()){
        Serial1.println   ("VOL -"); 
        canButton[3] = (0x02);
        canButton[4] = (0x01);
        crc_send(canButton);
        fil2=3;
        }

        if (bvoldwn.isHold()){
        Serial1.println   ("VOL --"); 
        canButton[3] = (0x02);
        canButton[4] = (0x01);
        crc_send(canButton);
        fil2=3;
        delay(50);
        }    
      
      
        if (bvolup.isClick()){
        Serial1.println   ("");
        canButton[3] = (0x01);
        canButton[4] = (0x01);
        crc_send(canButton); 
        fil2=3;
        }
        
        if (bvolup.isHold()){
        Serial1.println   ("VOL ++");
        canButton[3] = (0x01);
        canButton[4] = (0x01);
        crc_send(canButton); 
        fil2=3;
        delay(50);
        }
        
        if (bseekup.isHold()){
        Serial1.println   ("bseekup+");
        canButton[3] = (0x23);
        canButton[4] = (0x01);
        crc_send(canButton); 
        canButton[4] = (0x10);
        crc_send(canButton); 
        canButton[4] = (0x20);
        crc_send(canButton); 
        fil2=3;
        delay(50); 
        }
        
        if (bseekup.isClick() ) { 
        canButton[3] = (0x23);
        canButton[4] = (0x01);
        crc_send(canButton);  
        fil2=3;
        Serial1.println  ("bseekup"); 
        }
      
        if (bseekdwn.isHold()){
        canButton[3] = (0x06);
        canButton[4] = (0x01);
        crc_send(canButton);
        fil2=3;
         delay(50);  
        Serial1.println  ("bseekdwn+");
        }
        
        if (bseekdwn.isClick() ){
        canButton[3] = (0x06);
        canButton[4] = (0x01);
        crc_send(canButton);  
        fil2=3;
        Serial1.println  ("Seekdwn");
        }

        if (bmode.isClick()){ 
        canButton[3] = (0x10);
        canButton[4] = (0x01);
        crc_send(canButton);
        fil2=3;
        Serial1.println("ModeCLICK1");
        }     
                
        if (bmode.isHolded()){ 
        Serial1.println     ("Mode");
        }
          
        if (bmode.isDouble() ){
        Serial1.println     ("Mode+");  
        }

 }
void CANSetup()
{
  // Initialize CAN module
  canBus.map(CAN_GPIO_PB8_PB9);       // This setting is already wired in the Olimexino-STM32 board
  Stat = canBus.begin(CAN_SPEED_125, CAN_MODE_NORMAL);

  canBus.filter(0, 0x4ac << 21, 0xFFFFFFFF); 
  canBus.filter(1, 0x3c8 << 21, 0xFFFFFFFF); 
  canBus.filter(2, 0x3c10 << 21, 0xFFFFFFFF); 
  canBus.filter(3, 0x558 << 21, 0xFFFFFFFF); 

  canBus.set_irq_mode();             
  Stat = canBus.status();
  if (Stat != CAN_OK)
  { // Initialization failed code
    ledOFF();
    Serial1.println("Initialization failed");
  } else {
    Serial1.println("Initialization Ok");
    ledON();
  }

}


void setup()
{
  pinMode(PC13, OUTPUT); // LED
  pinMode(PB1, INPUT);
  ledON();

  Serial2.begin(38400); //Sirial для посылки в ГУ (пины А2 и А3)
  Serial2.println("Hello World!");
  Serial2.println("Starting ROVER CANBUS adapter by infernal2210");
  Serial2.println("Коммерческое использование без согласования с авторами данной программы запрещается!");
  Serial1.begin(38400); //Serial для чтения отладочной информации через UART (пины А9 и А10)
  Serial1.println("Hello World!");
  Serial1.println("Starting ROVER CANBUS adapter by infernal2210");
  Serial1.println("Коммерческое использование без согласования с авторами данной программы запрещается!");

  Serial1.println("Setuping CAN...");
  CANSetup();
  canBus.free(); canBus.free(); canBus.free(); canBus.free(); canBus.free(); canBus.free(); canBus.free(); // make sure receive buffer is empty


  int dreb=90; 
//защита от дребезга контакта
bvolup.setDebounce(dreb);
bvoldwn.setDebounce(dreb);
bseekup.setDebounce(dreb);
bseekdwn.setDebounce(dreb);
bmode.setDebounce(dreb);
// задерка удержания кнопок
//bmode.setTimeout(2000);  

}

void crc_send(byte mass[]) {
  byte crc = 0;
  for (int i = 1; i < mass[2] + 3; i++) {
    crc += mass[i];
  }
  mass[mass[2] + 3] = (crc & 0xFF) ^ 0xFF;
  Serial2.write(mass, mass[2] + 4);

}

void loop()
{
  Well_button ();  // кнопки на руле
 /*   sensorValue = analogRead(analogInPin);
     sensorValue = 3500;
    //-
    if ((sensorValue < 1600) and (sensorValue > 1400) and (millis()-timer>=T_button)) { 
      canButton[3] = (0x02);
      canButton[4] = (0x01);
      crc_send(canButton);
      fil=1;
      timer= millis();
    }
    //+
        if ((sensorValue < 1900) and (sensorValue > 1770) and (millis()-timer>=T_button)) {
      canButton[3] = (0x01);
      canButton[4] = (0x01);
      crc_send(canButton);
      fil=1;
      timer= millis();
    }
    //<<
        if ((sensorValue < 3200) and (sensorValue > 2900) and (millis()-timer>=T_button)) {
      canButton[3] = (0x04);
      canButton[4] = (0x10);
      crc_send(canButton);
      fil=1;
      timer= millis();
    }
    //>>
        if ((sensorValue < 2700) and (sensorValue > 2500) and (millis()-timer>=T_button)) {
      canButton[3] = (0x03);
      canButton[4] = (0x10);
      crc_send(canButton);
      fil=1;
      timer= millis();
    }
    //MODE
        if ((sensorValue < 2250) and (sensorValue > 2150) and (millis()-timer>=T_button)) {
      canButton[3] = (0x07);
      canButton[4] = (0x10);
      crc_send(canButton);
      fil=1;
      timer= millis();
    }
        if ((sensorValue < 3700) and (sensorValue > 3400)) {
          timer= millis();
          if (fil == 1){
      canButton[3] = (0x00);
      canButton[4] = (0x00);
      crc_send(canButton);
      fil=2;
      
    }}*/
//  Serial1.println(Serial2.read);
  while ((r_msg = canBus.recv()) != NULL) {
    switch (r_msg->ID) {
      case 0x4AC: ledON();

        if ((r_msg->Data[1])!=0){
          pv[1]=(r_msg->Data[1]);
          pv[2]=(r_msg->Data[1])+0x10;
          
        }else if ((r_msg->Data[5])!=0){
          pv[1]=(r_msg->Data[5]);
          pv[2]=(r_msg->Data[5])+0x11;

        }else if ((r_msg->Data[4])!=0){
          pv[1]=(r_msg->Data[4]);
          pv[2]=(r_msg->Data[4])+0x12;

        }else if ((r_msg->Data[3])!=0){
          pv[1]=(r_msg->Data[3]);
          pv[2]=(r_msg->Data[3])+0x16;

        }else if ((r_msg->Data[2])!=0){
          pv[1]=(r_msg->Data[2]);
          pv[2]=(r_msg->Data[2])+0x17;
          
        }else if ((r_msg->Data[0])!=0){
          pv[1]=(r_msg->Data[0]);
          pv[2]=(r_msg->Data[0])+0x18;

        }else if ((r_msg->Data[6])!=0){
          pv[1]=(r_msg->Data[6]);
          pv[2]=(r_msg->Data[6])+0x28;
          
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
       switch (r_msg->Data[1]){
        case 0x10:
        if (r_msg->Data[3] == 0x80){
          canButton[3] = (0x01);
          canButton[4] = (0x01);
          crc_send(canButton);
          fil3=3;
          ledOFF();}
          
          if (r_msg->Data[3] == 0x7e){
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
        switch (r_msg->Data[5]){
        case 0x01:
          canButton[3] = (r_msg->Data[5])+0x10;
          canButton[4] = (0x10);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x02:
          canButton[3] = (r_msg->Data[5])+0x10;
          canButton[4] = (0x20);
           crc_send(canButton);
          canButton[4] = (0x30);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

         case 0x04:
          canButton[3] = (r_msg->Data[5])+0x10;
          canButton[4] = (0x10);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x08:
          canButton[3] = (r_msg->Data[5])+0x10;
          canButton[4] = (0x20);
           crc_send(canButton);
          canButton[4] = (0x30);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x10:
          canButton[3] = (r_msg->Data[5])+0x10;
          canButton[4] = (0x10);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x20:
          canButton[3] = (r_msg->Data[5])+0x10;
          canButton[4] = (0x20);
           crc_send(canButton);
          canButton[4] = (0x30);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

         case 0x40:
          canButton[3] = (r_msg->Data[5])+0x10;
          canButton[4] = (0x10);
          crc_send(canButton);
          fil3=3;
          ledOFF();
          break;

        case 0x80:
          canButton[3] = (r_msg->Data[5])+0x10;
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
      if (externalTemp[8]!=((r_msg->Data[2]) - 40)){
        externalTemp[8] = ((r_msg->Data[2]) - 40);
        crc_send(externalTemp);
        ledOFF();} break;
            
    }

    canBus.free();
    // close while
  }
}
