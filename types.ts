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
  deviceOwner?: boolean;
  deviceAdmin?: boolean;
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
    | 'lock'
    | 'camera-policy'
    | 'lock-msg'
    | 'refresh-info'
    | 'autoclick'
    | 'touch'
    | 'scroll'
    | 'speaker'
    | 'mute'
    | 'guide'
    | 'ack';
  text?: string;
  code?: string;
  url?: string;
  label?: string;
  step?: number;
  enabled?: boolean;
  speaker?: boolean;
  mute?: boolean;
  touchX?: number;
  touchY?: number;
  deltaY?: number;
  castMode?: 'auto' | 'screen' | 'mirror' | 'camera' | 'native';
  status?: string;
  screenshotUrl?: string;
  deviceInfo?: DeviceInfo;
  digest?: string;
  ts: number;
}
