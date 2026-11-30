export type AppMode = 'control' | 'sender';

export interface DeviceInfo {
  brand?: string;
  model?: string;
  androidVersion?: string;
  network?: string;
  batteryPct?: number;
  charging?: boolean;
  screen?: string;
  nativeBridge?: boolean;
}

export interface BridgeMessage {
  id: string;
  action:
    | 'edit'
    | 'append'
    | 'replace'
    | 'clear'
    | 'screenshot'
    | 'ussd'
    | 'ussd-result'
    | 'device-info'
    | 'cast'
    | 'stop'
    | 'launch'
    | 'home'
    | 'back'
    | 'messages'
    | 'settings'
    | 'accessibility'
    | 'app-settings'
    | 'autoclick'
    | 'touch'
    | 'scroll'
    | 'guide'
    | 'ack';
  text?: string;
  code?: string;
  url?: string;
  label?: string;
  step?: number;
  enabled?: boolean;
  touchX?: number;
  touchY?: number;
  deltaY?: number;
  castMode?: 'auto' | 'screen' | 'mirror' | 'camera' | 'native';
  status?: string;
  screenshotUrl?: string;
  deviceInfo?: DeviceInfo;
  ts: number;
}
