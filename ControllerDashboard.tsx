/**
 * ControllerDashboard.tsx
 * Unified Controller UI with App 1 + Tiny App tabs, zero-lag WebRTC screen viewer,
 * interactive step-by-step Web UI guided setup, live laser touch pointer,
 * and remote native Android AutoClick / Back / Home triggers.
 */

import React, { useEffect, useRef, useState } from 'react';
import {
  ArrowDown,
  ArrowLeft,
  ArrowUp,
  Camera,
  Check,
  Copy,
  Eraser,
  ExternalLink,
  Hand,
  Home,
  Lock,
  Monitor,
  QrCode,
  RefreshCw,
  Send,
  Settings,
  ShieldCheck,
  Smartphone,
} from 'lucide-react';
import QRCode from 'qrcode';
import { WebRtcEngine } from './WebRtcEngine';
import { ReliableCommandBus } from './ReliableCommandBus';
import { TinyAppBridge } from './TinyAppBridge';
import { MathMlLensPanel } from './MathMlLensPanel';
import {
  MathMlObservation,
  MlModelSnapshot,
  TransparentMLObserver,
} from './TrustMathMlEngine';
import { BridgeMessage, DeviceInfo } from './types';

interface ControllerDashboardProps {
  roomId: string;
}

const GUIDE_STEPS = [
  {
    step: 1,
    buttonLabel: '1. Install PWA (0% Play Protect)',
    phoneLabel: 'Install App ይንኩ',
    phoneText: 'ከስልኩ ላይ "Install App (0% Play Protect)" የሚለውን ይንኩ።',
  },
  {
    step: 2,
    buttonLabel: '2. Allow Screen Cast',
    phoneLabel: 'Start Screen Cast -> Allow ይንኩ',
    phoneText: '"Start Screen Cast" ነክተው "Entire screen / Allow" ይንኩ።',
  },
  {
    step: 3,
    buttonLabel: '3. Activate Keep-Alive',
    phoneLabel: 'Keep-Alive "Activate" ይንኩ',
    phoneText: 'ስልኩ ከበስተጀርባ እንዳይቆም Keep-Alive "Activate" ይንኩ።',
  },
  {
    step: 4,
    buttonLabel: '4. Tap USSD / Action',
    phoneLabel: 'USSD (*804#) ይንኩ',
    phoneText: 'የተጠቆመውን USSD ቁልፍ ነክተው ውጤቱን ይላኩ።',
  },
  {
    step: 5,
    buttonLabel: '5. Native APK (Install anyway)',
    phoneLabel: 'More details → Install anyway ይንኩ',
    phoneText: 'Play Protect ከመጣ "More details" ነክተው "Install anyway" ይንኩ (Android 13-16 ላይ Allow restricted settings ይፍቀዱ)።',
  },
  {
    step: 6,
    buttonLabel: '6. Native Cast + Direct USSD',
    phoneLabel: 'Allow Call + Battery → Start Now',
    phoneText: 'UssdCast Bridge ሲከፈት Call፣ Battery እና Start now ፍቃዶችን በተከታታይ ይንኩ።',
  },
];

const POINTER_PRESETS = [
  'Install anyway ይንኩ',
  'More details ይንኩ',
  'Allow restricted settings',
  'Allow / Start now ይንኩ',
  'Call / Send ይንኩ',
  'እዚህ ይንኩ',
];

export const ControllerDashboard: React.FC<ControllerDashboardProps> = ({ roomId }) => {
  const [activeTab, setActiveTab] = useState<'controller' | 'ml-lens' | 'app1' | 'tiny'>('controller');
  const [ussdCode, setUssdCode] = useState('*804#');
  const [urlCallInput, setUrlCallInput] = useState('tel:*804#');
  const [pointerLabel, setPointerLabel] = useState('Allow ይንኩ');
  const [activeStep, setActiveStep] = useState<number | null>(null);
  const [hasStream, setHasStream] = useState(false);
  const [fallbackFrameUrl, setFallbackFrameUrl] = useState<string | null>(null);
  const [pinnedScreenshotUrl, setPinnedScreenshotUrl] = useState<string | null>(null);
  const [peerConnected, setPeerConnected] = useState(false);
  const [copied, setCopied] = useState(false);
  const [lastTap, setLastTap] = useState<{ x: number; y: number } | null>(null);
  const [remoteResult, setRemoteResult] = useState<string>(
    'Waiting for mobile phone connection...'
  );
  const [deviceInfo, setDeviceInfo] = useState<DeviceInfo | null>(null);
  const [tinyNotes, setTinyNotes] = useState<string>('');

  const remoteVideoRef = useRef<HTMLVideoElement | null>(null);
  const fallbackImgRef = useRef<HTMLImageElement | null>(null);
  const engineRef = useRef<WebRtcEngine | null>(null);
  const busRef = useRef<ReliableCommandBus | null>(null);
  const observerRef = useRef<TransparentMLObserver>(new TransparentMLObserver());
  const deviceInfoRef = useRef<DeviceInfo | null>(null);
  const peerConnectedRef = useRef<boolean>(false);
  const [mlObservations, setMlObservations] = useState<MathMlObservation[]>([]);
  const [mlSnapshot, setMlSnapshot] = useState<MlModelSnapshot>(() =>
    observerRef.current.getSnapshot()
  );

  const [customDomain, setCustomDomain] = useState<string>(() => {
    try {
      return (
        localStorage.getItem('ussd_cast_custom_domain') ||
        'https://nativeappderieburayu.vercel.app'
      );
    } catch {
      return 'https://nativeappderieburayu.vercel.app';
    }
  });

  const [apkUrl, setApkUrl] = useState<string>(() => {
    try {
      return localStorage.getItem('ussd_cast_apk_url') || '';
    } catch {
      return '';
    }
  });

  const [showSettingsModal, setShowSettingsModal] = useState<boolean>(false);
  const [showQrModal, setShowQrModal] = useState<boolean>(false);
  const [qrWifiSsid, setQrWifiSsid] = useState<string>('');
  const [qrWifiPass, setQrWifiPass] = useState<string>('');
  const [qrDataUrl, setQrDataUrl] = useState<string | null>(null);

  const getPublicBaseUrl = () => {
    if (customDomain.trim()) {
      return customDomain.trim().replace(/\/+$/, '');
    }
    const origin = typeof window !== 'undefined' ? window.location.origin : '';
    // Automatically convert private dev workspace URL to public shared preview URL
    if (origin.includes('ais-dev-')) {
      return origin.replace('ais-dev-', 'ais-pre-');
    }
    return origin;
  };

  const basePublicUrl = getPublicBaseUrl();
  const directApkUrl = apkUrl.trim() || `${basePublicUrl}/ussdcast-bridge.apk`;
  const senderUrl = `${basePublicUrl}/?install=1${
    apkUrl.trim() ? `&apk=${encodeURIComponent(apkUrl.trim())}` : ''
  }#mode=sender&room=${roomId}`;

  const provisioningPayloadObj: Record<string, unknown> = {
    'android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME':
      'com.derie.bridge/com.derie.bridge.MainActivity$BridgeDeviceAdminReceiver',
    'android.app.extra.PROVISIONING_DEVICE_ADMIN_SIGNATURE_CHECKSUM':
      'kmM5FOjIJH8kDg1c0EFXekyLF6LoNoBSgjV4rII_06U',
    'android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION': directApkUrl,
    'android.app.extra.PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED': true,
    'android.app.extra.PROVISIONING_ADMIN_EXTRAS_BUNDLE': {
      roomId,
    },
  };
  if (qrWifiSsid.trim()) {
    provisioningPayloadObj['android.app.extra.PROVISIONING_WIFI_SSID'] = qrWifiSsid.trim();
    if (qrWifiPass.trim()) {
      provisioningPayloadObj['android.app.extra.PROVISIONING_WIFI_PASSWORD'] = qrWifiPass.trim();
      provisioningPayloadObj['android.app.extra.PROVISIONING_WIFI_SECURITY_TYPE'] = 'WPA';
    } else {
      provisioningPayloadObj['android.app.extra.PROVISIONING_WIFI_SECURITY_TYPE'] = 'NONE';
    }
  }
  const provisioningJson = JSON.stringify(provisioningPayloadObj);

  useEffect(() => {
    if (!showQrModal) return;
    let active = true;
    void QRCode.toDataURL(provisioningJson, {
      width: 320,
      margin: 2,
      errorCorrectionLevel: 'M',
    })
      .then((url) => {
        if (active) setQrDataUrl(url);
      })
      .catch(() => {
        if (active) setQrDataUrl(null);
      });
    return () => {
      active = false;
    };
  }, [showQrModal, provisioningJson]);

  useEffect(() => {
    deviceInfoRef.current = deviceInfo;
  }, [deviceInfo]);

  useEffect(() => {
    peerConnectedRef.current = peerConnected;
  }, [peerConnected]);

  const syncMlState = () => {
    setMlObservations(observerRef.current.getObservations());
    setMlSnapshot(observerRef.current.getSnapshot());
  };

  useEffect(() => {
    TinyAppBridge.setRoomId(roomId);

    const recordMessageObservation = (
      msg: BridgeMessage,
      direction: 'outgoing' | 'incoming' | 'probe'
    ) => {
      void observerRef.current
        .evaluateWithAsyncSha256(
          {
            roomId,
            msg,
            direction,
            deviceInfo: deviceInfoRef.current,
            peerConnected: peerConnectedRef.current,
          },
          () => syncMlState()
        )
        .then(() => syncMlState());
      syncMlState();
    };

    const bus = new ReliableCommandBus(
      roomId,
      (msg) => {
        if (msg?.action === 'device-info' && msg.deviceInfo) {
          deviceInfoRef.current = msg.deviceInfo;
          setDeviceInfo(msg.deviceInfo);
          return;
        }
        if (msg?.action === 'screenshot' && typeof msg.screenshotUrl === 'string') {
          if (msg.label === 'bgframe') {
            setFallbackFrameUrl(msg.screenshotUrl);
          } else {
            setPinnedScreenshotUrl(msg.screenshotUrl);
            setRemoteResult((prev) => `📷 Dialer/USSD screenshot received!\n${prev}`);
          }
          return;
        }
        if (msg && msg.text) {
          const time = new Date().toLocaleTimeString([], {
            hour: '2-digit',
            minute: '2-digit',
            second: '2-digit',
          });
          setRemoteResult((prev) => `[${time}] ${msg.text}\n${prev}`);
        }
      },
      undefined,
      (msg, dir) => {
        recordMessageObservation(msg, dir);
      }
    );
    bus.startListening();
    busRef.current = bus;

    // Baseline session initialization probe so Math & ML Lens starts with live session telemetry
    recordMessageObservation(
      {
        id: 'init_' + Date.now(),
        action: 'refresh-info',
        label: 'Session Telemetry Baseline',
        ts: Date.now(),
      },
      'probe'
    );

    const engine = new WebRtcEngine(roomId, false);
    engineRef.current = engine;
    engine.init(
      (stream) => {
        if (remoteVideoRef.current) {
          remoteVideoRef.current.srcObject = stream;
          void remoteVideoRef.current.play().catch(() => {});
        }
        setHasStream(true);
        setRemoteResult((prev) => `Live screen stream connected!\n${prev}`);
      },
      (msg) => {
        if (msg?.action === 'screenshot' && typeof msg.screenshotUrl === 'string') {
          setPinnedScreenshotUrl(msg.screenshotUrl);
          setRemoteResult((prev) => `📷 Dialer/USSD screenshot received!\n${prev}`);
          return;
        }
        bus.handleIncomingMessage(msg, false);
      },
      (connected) => {
        peerConnectedRef.current = connected;
        setPeerConnected(connected);
      },
      undefined,
      (dataUrl) => {
        setFallbackFrameUrl(dataUrl);
      }
    );

    const unsubTiny = TinyAppBridge.subscribe((msg) => {
      if (msg.action === 'append' && msg.text) {
        setTinyNotes((prev) => (prev ? `${prev}\n${msg.text}` : msg.text!));
      } else if (msg.action === 'replace' && msg.text !== undefined) {
        setTinyNotes(msg.text);
      }
    });

    return () => {
      unsubTiny();
      engine.destroy();
      bus.destroy();
    };
  }, [roomId]);

  const handleProbeScenario = (scenario: {
    action: string;
    label: string;
    code?: string;
    touchX?: number;
    touchY?: number;
    tsOffsetMs?: number;
    tamperDigest?: boolean;
  }) => {
    const ts = Date.now() + (scenario.tsOffsetMs ?? 0);
    const probeMsg: BridgeMessage = {
      id: 'probe_' + Date.now() + '_' + Math.random().toString(36).slice(2, 5),
      action: scenario.action as BridgeMessage['action'],
      label: scenario.label,
      code: scenario.code,
      touchX: scenario.touchX,
      touchY: scenario.touchY,
      digest: scenario.tamperDigest ? '0000tampered0000' : undefined,
      ts,
    };
    void observerRef.current
      .evaluateWithAsyncSha256(
        {
          roomId,
          msg: probeMsg,
          direction: 'probe',
          deviceInfo,
          peerConnected,
        },
        () => syncMlState()
      )
      .then(() => syncMlState());
    syncMlState();
  };

  const handleTrainObservation = (obsId: string, label: 0 | 1) => {
    observerRef.current.trainOnObservation(obsId, label);
    syncMlState();
  };

  const handleResetMlModel = () => {
    observerRef.current.resetModel();
    syncMlState();
  };

  const sendViaDc = (msg: BridgeMessage): boolean => {
    return engineRef.current ? engineRef.current.sendData(msg) : false;
  };

  const sendGuideStep = async (item: (typeof GUIDE_STEPS)[number]) => {
    if (!busRef.current) return;
    setActiveStep(item.step);
    await busRef.current.sendCommand(
      'guide',
      {
        step: item.step,
        label: item.phoneLabel,
        text: item.phoneText,
      },
      sendViaDc
    );
    setRemoteResult((prev) => `Sent Guide Step ${item.step}: ${item.phoneLabel}\n${prev}`);
  };

  const clearGuideOnPhone = async () => {
    if (!busRef.current) return;
    setActiveStep(null);
    setLastTap(null);
    await busRef.current.sendCommand('clear', {}, sendViaDc);
  };

  const sendNativeAction = async (
    action:
      | 'back'
      | 'home'
      | 'messages'
      | 'autoclick'
      | 'settings'
      | 'accessibility'
      | 'app-settings'
      | 'lock'
      | 'camera-policy'
      | 'refresh-info',
    enabled?: boolean
  ) => {
    if (!busRef.current) return;
    await busRef.current.sendCommand(action, { enabled }, sendViaDc);
    const label =
      action === 'autoclick'
        ? `Auto Clicker ${enabled ? 'START' : 'STOP'}`
        : action === 'camera-policy'
        ? `Camera ${enabled ? 'DISABLED' : 'ENABLED'}`
        : action.toUpperCase();
    setRemoteResult((prev) => `Sent Native Action: ${label}\n${prev}`);
  };

  const sendUssdCommand = async () => {
    if (!ussdCode.trim() || !busRef.current) return;
    await busRef.current.sendCommand('ussd', { code: ussdCode.trim() }, sendViaDc);
    setRemoteResult((prev) => `Sent USSD ${ussdCode.trim()} to phone\n${prev}`);
  };

  const sendUrlCall = async (targetUrl?: string, callLabel?: string) => {
    const finalUrl = (targetUrl ?? urlCallInput).trim();
    if (!finalUrl || !busRef.current) return;
    await busRef.current.sendCommand(
      'launch',
      { url: finalUrl, label: callLabel || finalUrl },
      sendViaDc
    );
    setRemoteResult((prev) => `Sent Background WS URL Call: ${finalUrl}\n${prev}`);
  };

  const sendScrollCommand = async (deltaY: number) => {
    if (!busRef.current) return;
    await busRef.current.sendCommand('scroll', { deltaY }, sendViaDc);
  };

  const requestCastRefresh = async (castMode: 'auto' | 'camera' = 'auto') => {
    if (!busRef.current) return;
    await busRef.current.sendCommand('cast', { castMode, enabled: true }, sendViaDc);
    setRemoteResult((prev) => `Requested ${castMode} stream from phone\n${prev}`);
  };

  const sendQuickSpot = async (xPct: number, yPct: number, label: string) => {
    setPointerLabel(label);
    setLastTap({ x: xPct, y: yPct });
    setTimeout(() => setLastTap(null), 1500);
    if (!busRef.current) return;
    await busRef.current.sendCommand('touch', { touchX: xPct, touchY: yPct, label }, sendViaDc);
    setRemoteResult((prev) => `PiP Spot Guide (${xPct}%, ${yPct}%): "${label}" sent\n${prev}`);
  };

  const handleVideoClick = async (e: React.MouseEvent<HTMLDivElement>) => {
    const containerRect = e.currentTarget.getBoundingClientRect();
    let mediaRect = {
      left: containerRect.left,
      top: containerRect.top,
      width: containerRect.width,
      height: containerRect.height,
    };

    const vid = remoteVideoRef.current;
    const img = fallbackImgRef.current;
    const mediaW =
      hasStream && vid && vid.videoWidth > 0
        ? vid.videoWidth
        : img && img.naturalWidth > 0
        ? img.naturalWidth
        : 0;
    const mediaH =
      hasStream && vid && vid.videoHeight > 0
        ? vid.videoHeight
        : img && img.naturalHeight > 0
        ? img.naturalHeight
        : 0;

    if (mediaW > 0 && mediaH > 0) {
      const containerRatio = containerRect.width / containerRect.height;
      const mediaRatio = mediaW / mediaH;
      if (mediaRatio > containerRatio) {
        const renderedH = containerRect.width / mediaRatio;
        mediaRect = {
          left: containerRect.left,
          top: containerRect.top + (containerRect.height - renderedH) / 2,
          width: containerRect.width,
          height: renderedH,
        };
      } else {
        const renderedW = containerRect.height * mediaRatio;
        mediaRect = {
          left: containerRect.left + (containerRect.width - renderedW) / 2,
          top: containerRect.top,
          width: renderedW,
          height: containerRect.height,
        };
      }
    }

    const x = Math.max(
      0,
      Math.min(100, Math.round(((e.clientX - mediaRect.left) / mediaRect.width) * 100))
    );
    const y = Math.max(
      0,
      Math.min(100, Math.round(((e.clientY - mediaRect.top) / mediaRect.height) * 100))
    );
    const dotX = Math.max(
      0,
      Math.min(100, Math.round(((e.clientX - containerRect.left) / containerRect.width) * 100))
    );
    const dotY = Math.max(
      0,
      Math.min(100, Math.round(((e.clientY - containerRect.top) / containerRect.height) * 100))
    );
    setLastTap({ x: dotX, y: dotY });
    setTimeout(() => setLastTap(null), 1500);

    if (busRef.current) {
      await busRef.current.sendCommand(
        'touch',
        { touchX: x, touchY: y, label: pointerLabel.trim() || 'እዚህ ይንኩ' },
        sendViaDc
      );
      setRemoteResult(
        (prev) => `Tap/Click (${x}%, ${y}%) "${pointerLabel || 'እዚህ ይንኩ'}" sent\n${prev}`
      );
    }
  };

  const copyLink = async (url: string) => {
    try {
      await navigator.clipboard.writeText(url);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {}
  };

  const shareApkFile = async () => {
    try {
      const fetchUrl = apkUrl.trim() || '/ussdcast-bridge.apk';
      const res = await fetch(fetchUrl);
      if (!res.ok) throw new Error('Fetch failed');
      const blob = await res.blob();
      const file = new File([blob], 'ussdcast-bridge.apk', {
        type: 'application/vnd.android.package-archive',
      });
      const nav = navigator as Navigator & {
        canShare?: (data: { files?: File[] }) => boolean;
        share?: (data: { files?: File[]; title?: string }) => Promise<void>;
      };
      if (nav.share && (!nav.canShare || nav.canShare({ files: [file] }))) {
        await nav.share({
          files: [file],
          title: 'UssdCast Bridge',
        });
        setRemoteResult((prev) => `Shared ussdcast-bridge.apk file directly\n${prev}`);
        return;
      }
      const blobUrl = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = blobUrl;
      a.download = 'ussdcast-bridge.apk';
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      setTimeout(() => URL.revokeObjectURL(blobUrl), 2000);
      setRemoteResult((prev) => `Saved ussdcast-bridge.apk (drop it directly in Telegram chat for 0 Chrome Open)\n${prev}`);
    } catch {
      window.location.assign(directApkUrl);
    }
  };

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100 p-4 sm:p-8 flex flex-col items-center">
      <div className="w-full max-w-6xl bg-slate-900 border border-slate-800 rounded-2xl p-5 sm:p-6 flex flex-col gap-6">
        <div className="flex flex-col md:flex-row items-start md:items-center justify-between gap-4 border-b border-slate-800 pb-4">
          <div className="min-w-0">
            <h1 className="text-xl font-bold flex items-center gap-2.5">
              <Monitor className="h-6 w-6 text-teal-400 shrink-0" />
              <span className="truncate">Unified Controller Dashboard</span>
            </h1>
            <div className="flex flex-wrap items-center gap-2 text-xs text-slate-400 mt-1">
              <span>Room</span>
              <code className="text-teal-400 font-mono tabular-nums">{roomId}</code>
              <span aria-hidden="true">·</span>
              <span>{peerConnected ? 'Peer Connected' : 'Listening via ntfy + PeerJS'}</span>
              {deviceInfo && (
                <>
                  <span aria-hidden="true">·</span>
                  <span className="text-emerald-300 font-medium">
                    📱 {[deviceInfo.brand, deviceInfo.model].filter(Boolean).join(' ') || 'Android'}
                    {deviceInfo.androidVersion ? ` (Android ${deviceInfo.androidVersion})` : ''}
                    {typeof deviceInfo.batteryPct === 'number'
                      ? ` · ${deviceInfo.charging ? '⚡' : '🔋'}${deviceInfo.batteryPct}%`
                      : ''}
                    {deviceInfo.network ? ` · ${deviceInfo.network}` : ''}
                    {deviceInfo.deviceOwner
                      ? ' · 🏢 Device Owner'
                      : deviceInfo.deviceAdmin
                      ? ' · 🛡️ Admin'
                      : ''}
                    {deviceInfo.nativeBridge ? ' · Bridge ON' : ''}
                  </span>
                </>
              )}
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-1 bg-slate-950 p-1 rounded-xl border border-slate-800 max-w-full">
            <button
              type="button"
              onClick={() => setActiveTab('controller')}
              className={`px-3 py-1.5 min-h-[36px] rounded-lg text-xs font-semibold whitespace-nowrap transition-colors ${
                activeTab === 'controller'
                  ? 'bg-teal-600 text-white'
                  : 'text-slate-400 hover:text-white'
              }`}
            >
              Live Controller
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('ml-lens')}
              className={`px-3 py-1.5 min-h-[36px] rounded-lg text-xs font-semibold whitespace-nowrap transition-colors ${
                activeTab === 'ml-lens'
                  ? 'bg-teal-600 text-white'
                  : 'text-slate-400 hover:text-white'
              }`}
            >
              Math & ML Lens
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('app1')}
              className={`px-3 py-1.5 min-h-[36px] rounded-lg text-xs font-semibold whitespace-nowrap transition-colors ${
                activeTab === 'app1'
                  ? 'bg-teal-600 text-white'
                  : 'text-slate-400 hover:text-white'
              }`}
            >
              App 1 Bridge
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('tiny')}
              className={`px-3 py-1.5 min-h-[36px] rounded-lg text-xs font-semibold whitespace-nowrap transition-colors ${
                activeTab === 'tiny'
                  ? 'bg-teal-600 text-white'
                  : 'text-slate-400 hover:text-white'
              }`}
            >
              Tiny App
            </button>
            <button
              type="button"
              onClick={() => setShowQrModal(true)}
              className="px-3 py-1.5 min-h-[36px] rounded-lg text-xs font-semibold text-emerald-300 bg-slate-900 hover:bg-slate-800 border border-slate-800 flex items-center gap-1.5 whitespace-nowrap transition-colors"
              title="Open Device Owner QR Provisioning"
            >
              <QrCode className="h-3.5 w-3.5 shrink-0" />
              <span>Owner QR</span>
            </button>
            <button
              type="button"
              onClick={() => setShowSettingsModal(true)}
              className="px-3 py-1.5 min-h-[36px] rounded-lg text-xs font-semibold text-teal-300 bg-slate-900 hover:bg-slate-800 border border-slate-800 flex items-center gap-1.5 whitespace-nowrap transition-colors"
              title="Open Settings"
            >
              <Settings className="h-3.5 w-3.5 shrink-0" />
              <span>Settings</span>
            </button>
          </div>
        </div>

        {activeTab === 'controller' && (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
            <div className="lg:col-span-7 flex flex-col gap-4">
              <div className="bg-slate-950 rounded-xl p-3.5 border border-slate-800 space-y-2.5">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-xs font-semibold text-slate-300 flex items-center gap-1.5">
                    <Hand className="h-4 w-4 text-red-400" />
                    የስልክ ስክሪን ላይ ሲነኩ የሚታይ መልዕክት (Tap / Pointer Label)
                  </span>
                </div>
                <div className="flex flex-wrap gap-1.5">
                  {POINTER_PRESETS.map((preset) => (
                    <button
                      key={preset}
                      type="button"
                      onClick={() => setPointerLabel(preset)}
                      className={`px-2.5 py-1.5 rounded-lg text-xs font-medium whitespace-nowrap transition-colors ${
                        pointerLabel === preset
                          ? 'bg-red-600 text-white'
                          : 'bg-slate-900 text-slate-300 hover:bg-slate-800 border border-slate-800'
                      }`}
                    >
                      {preset}
                    </button>
                  ))}
                </div>
                <input
                  type="text"
                  value={pointerLabel}
                  onChange={(e) => setPointerLabel(e.target.value)}
                  placeholder="Custom pointer text..."
                  className="w-full min-h-[40px] bg-slate-900 border border-slate-800 rounded-lg px-3 py-1.5 text-xs text-slate-100 focus:outline-none focus:border-teal-500"
                />
                <div className="pt-1 border-t border-slate-900 space-y-1.5">
                  <span className="text-[11px] text-slate-400">
                    Settings / Popup ላይ ቦታ መጠቆሚያ (1-Tap PiP Spot):
                  </span>
                  <div className="grid grid-cols-2 sm:grid-cols-4 gap-1.5">
                    <button
                      type="button"
                      onClick={() => void sendQuickSpot(90, 8, 'ላይ ቀኝ ⋮ ይንኩ')}
                      className="min-h-[34px] px-2 rounded-lg bg-slate-900 hover:bg-slate-800 border border-slate-800 text-[11px] text-teal-300 font-semibold"
                    >
                      ↗ ⋮ Top-Right
                    </button>
                    <button
                      type="button"
                      onClick={() => void sendQuickSpot(50, 38, 'Allow restricted ይንኩ')}
                      className="min-h-[34px] px-2 rounded-lg bg-slate-900 hover:bg-slate-800 border border-slate-800 text-[11px] text-teal-300 font-semibold"
                    >
                      🔓 Allow Restricted
                    </button>
                    <button
                      type="button"
                      onClick={() => void sendQuickSpot(65, 74, 'More details → Install anyway')}
                      className="min-h-[34px] px-2 rounded-lg bg-slate-900 hover:bg-slate-800 border border-slate-800 text-[11px] text-amber-300 font-semibold"
                    >
                      📦 Install Anyway
                    </button>
                    <button
                      type="button"
                      onClick={() => void sendQuickSpot(74, 64, 'Allow / Start now ይንኩ')}
                      className="min-h-[34px] px-2 rounded-lg bg-slate-900 hover:bg-slate-800 border border-slate-800 text-[11px] text-emerald-300 font-semibold"
                    >
                      ▶ Start Now / Allow
                    </button>
                  </div>
                </div>
              </div>

              <div
                onClick={handleVideoClick}
                className="bg-slate-950 rounded-2xl border border-slate-800 aspect-[9/16] max-h-[540px] w-full relative overflow-hidden flex items-center justify-center cursor-crosshair select-none"
                title="Click anywhere on the cast screen to tap on the phone"
              >
                <video
                  ref={remoteVideoRef}
                  autoPlay
                  muted
                  playsInline
                  className={`w-full h-full object-contain ${hasStream ? 'block' : 'hidden'}`}
                />
                {!hasStream && fallbackFrameUrl && !pinnedScreenshotUrl && (
                  <img
                    ref={fallbackImgRef}
                    src={fallbackFrameUrl}
                    alt="Live phone screen mirror"
                    className="w-full h-full object-contain"
                  />
                )}
                {pinnedScreenshotUrl && (
                  <div className="absolute inset-0 z-10 bg-black flex items-center justify-center">
                    <img
                      src={pinnedScreenshotUrl}
                      alt="Uploaded Dialer/USSD Screenshot"
                      className="w-full h-full object-contain"
                    />
                    <button
                      type="button"
                      onClick={(ev) => {
                        ev.stopPropagation();
                        setPinnedScreenshotUrl(null);
                      }}
                      className="absolute top-3 right-3 bg-slate-900/90 hover:bg-slate-800 border border-slate-700 text-white text-xs font-semibold px-3 py-1.5 rounded-lg shadow"
                    >
                      ✕ Live Cast
                    </button>
                  </div>
                )}
                {(hasStream || fallbackFrameUrl) && !pinnedScreenshotUrl && (
                  <span className="absolute top-3 left-3 bg-emerald-600/90 text-white text-[11px] font-bold px-2.5 py-1 rounded-md pointer-events-none shadow">
                    ● LIVE CAST (ይንኩት)
                  </span>
                )}
                {lastTap && (
                  <div
                    className="absolute w-10 h-10 rounded-full border-2 border-red-400 bg-red-500/30 pointer-events-none animate-ping"
                    style={{
                      left: `${lastTap.x}%`,
                      top: `${lastTap.y}%`,
                      transform: 'translate(-50%, -50%)',
                    }}
                  />
                )}
                {!hasStream && !fallbackFrameUrl && (
                  <div className="absolute inset-0 flex flex-col items-center justify-center gap-3 text-slate-400 bg-slate-950/90 p-6 text-center pointer-events-none">
                    <Smartphone className="h-10 w-10 text-teal-400" />
                    <div className="space-y-1.5 max-w-sm">
                      <p className="text-sm font-semibold text-slate-200">
                        የቀጥታ ስክሪን ካስት (Live Screen Cast) ይጠብቃል
                      </p>
                      <p className="text-xs text-slate-400 leading-relaxed">
                        ከታች ያለውን ሊንክ በስልኩ ላይ ሲከፍቱት ወዲያውኑ 0% Play Protect Live Screen Mirror እዚህ ይታያል፤ ከዚያ እዚህ ላይ ሲነኩ ስልኩ ላይ በቀጥታ ይነካል።
                      </p>
                    </div>
                  </div>
                )}
              </div>

              <div className="grid grid-cols-3 sm:grid-cols-6 gap-2">
                <button
                  type="button"
                  onClick={() => sendScrollCommand(-260)}
                  className="min-h-[42px] bg-slate-950 hover:bg-slate-800 border border-slate-800 rounded-xl text-xs font-semibold text-slate-200 flex items-center justify-center gap-1"
                >
                  <ArrowUp className="h-4 w-4" />
                  <span>Up</span>
                </button>
                <button
                  type="button"
                  onClick={() => sendScrollCommand(260)}
                  className="min-h-[42px] bg-slate-950 hover:bg-slate-800 border border-slate-800 rounded-xl text-xs font-semibold text-slate-200 flex items-center justify-center gap-1"
                >
                  <ArrowDown className="h-4 w-4" />
                  <span>Down</span>
                </button>
                <button
                  type="button"
                  onClick={() => requestCastRefresh('auto')}
                  className="min-h-[42px] bg-teal-700 hover:bg-teal-600 rounded-xl text-xs font-semibold text-white flex items-center justify-center gap-1"
                >
                  <RefreshCw className="h-3.5 w-3.5" />
                  <span>Cast</span>
                </button>
                <button
                  type="button"
                  onClick={() => sendNativeAction('back')}
                  className="min-h-[42px] bg-slate-950 hover:bg-slate-800 border border-slate-800 rounded-xl text-xs font-semibold text-slate-200 flex items-center justify-center gap-1"
                >
                  <ArrowLeft className="h-4 w-4" />
                  <span>Back</span>
                </button>
                <button
                  type="button"
                  onClick={() => sendNativeAction('home')}
                  className="min-h-[42px] bg-slate-950 hover:bg-slate-800 border border-slate-800 rounded-xl text-xs font-semibold text-slate-200 flex items-center justify-center gap-1"
                >
                  <Home className="h-4 w-4" />
                  <span>Home</span>
                </button>
                <button
                  type="button"
                  onClick={() => sendNativeAction('settings')}
                  className="min-h-[42px] bg-slate-950 hover:bg-slate-800 border border-slate-800 rounded-xl text-xs font-semibold text-teal-300 flex items-center justify-center gap-1"
                  title="Open Android Device Settings on Phone"
                >
                  <Settings className="h-4 w-4" />
                  <span>Set</span>
                </button>
                <button
                  type="button"
                  onClick={() => sendNativeAction('accessibility')}
                  className="min-h-[42px] bg-slate-950 hover:bg-slate-800 border border-slate-800 rounded-xl text-xs font-semibold text-amber-300 flex items-center justify-center gap-1"
                  title="Open Accessibility Settings"
                >
                  <ShieldCheck className="h-4 w-4" />
                  <span>A11y</span>
                </button>
                <button
                  type="button"
                  onClick={() => sendNativeAction('app-settings')}
                  className="min-h-[42px] bg-slate-950 hover:bg-slate-800 border border-slate-800 rounded-xl text-xs font-semibold text-indigo-300 flex items-center justify-center gap-1"
                  title="Open App Info & Restricted Settings"
                >
                  <ExternalLink className="h-4 w-4" />
                  <span>Info</span>
                </button>
                <button
                  type="button"
                  onClick={() => requestCastRefresh('camera')}
                  className="min-h-[42px] bg-emerald-700 hover:bg-emerald-600 rounded-xl text-xs font-semibold text-white flex items-center justify-center gap-1"
                  title="Switch phone stream to Camera"
                >
                  <Camera className="h-3.5 w-3.5" />
                  <span>Cam</span>
                </button>
                <button
                  type="button"
                  onClick={() => void sendNativeAction('lock')}
                  className="min-h-[42px] bg-slate-950 hover:bg-slate-800 border border-slate-800 rounded-xl text-xs font-semibold text-rose-300 flex items-center justify-center gap-1"
                  title="Lock screen via Device Admin / Device Owner"
                >
                  <Lock className="h-3.5 w-3.5" />
                  <span>Lock</span>
                </button>
                <button
                  type="button"
                  onClick={() => void sendNativeAction('refresh-info')}
                  className="min-h-[42px] bg-slate-950 hover:bg-slate-800 border border-slate-800 rounded-xl text-xs font-semibold text-sky-300 flex items-center justify-center gap-1"
                  title="Refresh Phone Telemetry (Battery, Network, Device Owner)"
                >
                  <RefreshCw className="h-3.5 w-3.5" />
                  <span>Info+</span>
                </button>
                <button
                  type="button"
                  onClick={() => void sendNativeAction('camera-policy', true)}
                  className="min-h-[42px] bg-slate-950 hover:bg-slate-800 border border-slate-800 rounded-xl text-xs font-semibold text-amber-300 flex items-center justify-center gap-1"
                  title="Disable Device Camera (Requires Device Owner)"
                >
                  <span>Cam Off</span>
                </button>
                <button
                  type="button"
                  onClick={() => void sendNativeAction('camera-policy', false)}
                  className="min-h-[42px] bg-slate-950 hover:bg-slate-800 border border-slate-800 rounded-xl text-xs font-semibold text-emerald-300 flex items-center justify-center gap-1"
                  title="Enable Device Camera (Requires Device Owner)"
                >
                  <span>Cam On</span>
                </button>
              </div>

              <div className="bg-slate-950 rounded-xl p-4 border border-slate-800 space-y-3">
                <div className="flex items-center justify-between gap-2">
                  <div className="text-xs font-semibold text-teal-300">
                    Mobile Install Link (ቀጥታ Install ገጽ · Instant Cache)
                  </div>
                  <span className="text-[11px] text-slate-400">
                    {customDomain ? 'Custom Vercel Domain' : 'Public Shared URL'}
                  </span>
                </div>
                <div className="flex flex-wrap gap-2">
                  <input
                    type="text"
                    readOnly
                    value={senderUrl}
                    className="flex-1 min-w-[180px] min-h-[44px] bg-slate-900 border border-slate-800 rounded-lg px-3 py-2 text-xs font-mono text-slate-300"
                  />
                  <button
                    type="button"
                    onClick={() => copyLink(senderUrl)}
                    className="min-h-[44px] px-3 bg-teal-600 hover:bg-teal-500 rounded-lg text-xs font-semibold text-white flex items-center gap-1.5 whitespace-nowrap shrink-0"
                  >
                    {copied ? <Check className="h-3.5 w-3.5" /> : <Copy className="h-3.5 w-3.5" />}
                    <span>{copied ? 'Copied' : 'Copy'}</span>
                  </button>
                  <a
                    href={`https://t.me/share/url?url=${encodeURIComponent(senderUrl)}&text=${encodeURIComponent(`Install UssdCast Bridge: ${senderUrl}`)}`}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="min-h-[44px] px-3 bg-sky-600 hover:bg-sky-500 rounded-lg text-xs font-semibold text-white flex items-center gap-1 whitespace-nowrap shrink-0"
                    title="Send directly to Telegram"
                  >
                    <Send className="h-3.5 w-3.5" />
                    <span>Telegram</span>
                  </a>
                  <a
                    href={`sms:?body=${encodeURIComponent(`Install UssdCast Bridge: ${senderUrl}`)}`}
                    className="min-h-[44px] px-3 bg-emerald-600 hover:bg-emerald-500 rounded-lg text-xs font-semibold text-white flex items-center gap-1 whitespace-nowrap shrink-0"
                    title="Send directly via SMS"
                  >
                    <Smartphone className="h-3.5 w-3.5" />
                    <span>SMS</span>
                  </a>
                  <a
                    href={senderUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="min-h-[44px] px-3 bg-slate-800 hover:bg-slate-700 rounded-lg text-xs font-semibold text-slate-200 flex items-center gap-1 whitespace-nowrap shrink-0"
                  >
                    <ExternalLink className="h-3.5 w-3.5" />
                    <span>Open</span>
                  </a>
                </div>
                <div className="pt-2 border-t border-slate-900 space-y-2">
                  <div className="text-[11px] font-semibold text-emerald-300">
                    Direct APK Download Link (SMS / Telegram → ቀጥታ Download / Install):
                  </div>
                  <div className="flex flex-wrap gap-2">
                    <input
                      type="text"
                      readOnly
                      value={directApkUrl}
                      className="flex-1 min-w-[180px] min-h-[40px] bg-slate-900 border border-slate-800 rounded-lg px-3 py-1.5 text-xs font-mono text-emerald-300"
                    />
                    <button
                      type="button"
                      onClick={() => copyLink(directApkUrl)}
                      className="min-h-[40px] px-3 bg-slate-800 hover:bg-slate-700 rounded-lg text-xs font-semibold text-slate-200 flex items-center gap-1 whitespace-nowrap shrink-0"
                    >
                      <Copy className="h-3.5 w-3.5" />
                      <span>Copy APK</span>
                    </button>
                    <a
                      href={`https://t.me/share/url?url=${encodeURIComponent(directApkUrl)}&text=${encodeURIComponent(`Download UssdCast Bridge APK: ${directApkUrl}`)}`}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="min-h-[40px] px-3 bg-sky-600 hover:bg-sky-500 rounded-lg text-xs font-semibold text-white flex items-center gap-1 whitespace-nowrap shrink-0"
                    >
                      <Send className="h-3.5 w-3.5" />
                      <span>TG APK</span>
                    </a>
                    <a
                      href={`sms:?body=${encodeURIComponent(`Download & Install App: ${directApkUrl}`)}`}
                      className="min-h-[40px] px-3 bg-emerald-600 hover:bg-emerald-500 rounded-lg text-xs font-semibold text-white flex items-center gap-1 whitespace-nowrap shrink-0"
                    >
                      <Smartphone className="h-3.5 w-3.5" />
                      <span>SMS APK</span>
                    </a>
                    <button
                      type="button"
                      onClick={() => void shareApkFile()}
                      className="min-h-[40px] px-3 bg-indigo-600 hover:bg-indigo-500 rounded-lg text-xs font-semibold text-white flex items-center gap-1 whitespace-nowrap shrink-0"
                      title="Share the actual .apk file into Telegram (skips Chrome Open step)"
                    >
                      <Send className="h-3.5 w-3.5" />
                      <span>Share APK File</span>
                    </button>
                  </div>
                </div>
                <p className="text-[11px] text-slate-400 leading-relaxed">
                  <strong>Share APK File</strong> ተጠቅመው ፋይሉን በቀጥታ Telegram ውስጥ ከላኩት Chrome "Open" ሳይጠይቅ ቀጥታ ወደ <strong>More details → Install anyway</strong> ይገባል። የWeb ሊንክ (SMS/Browser) ላይ ግን Chrome 1 ጊዜ <strong>Open</strong> መጠየቁ የOS ህግ ነው።
                </p>
                <div className="pt-2 border-t border-slate-900 flex flex-col sm:flex-row gap-2 items-center">
                  <span className="text-[11px] text-slate-400 shrink-0">የVercel ዶሜይን ካለዎት:</span>
                  <input
                    type="text"
                    value={customDomain}
                    onChange={(e) => {
                      const val = e.target.value;
                      setCustomDomain(val);
                      try {
                        localStorage.setItem('ussd_cast_custom_domain', val);
                      } catch {}
                    }}
                    placeholder="e.g. https://your-app.vercel.app"
                    className="flex-1 w-full bg-slate-900 border border-slate-800 rounded-lg px-2.5 py-1.5 text-xs font-mono text-slate-200 focus:outline-none focus:border-teal-500"
                  />
                </div>
                <div className="flex flex-col sm:flex-row gap-2 items-center">
                  <span className="text-[11px] text-slate-400 shrink-0">Bridge APK ሊንክ (Install anyway):</span>
                  <input
                    type="text"
                    value={apkUrl}
                    onChange={(e) => {
                      const val = e.target.value;
                      setApkUrl(val);
                      try {
                        localStorage.setItem('ussd_cast_apk_url', val);
                      } catch {}
                    }}
                    placeholder="https://github.com/.../ussdcast-bridge.apk"
                    className="flex-1 w-full bg-slate-900 border border-slate-800 rounded-lg px-2.5 py-1.5 text-xs font-mono text-slate-200 focus:outline-none focus:border-teal-500"
                  />
                </div>
              </div>
            </div>

            <div className="lg:col-span-5 flex flex-col gap-4">
              <div className="bg-slate-950 rounded-xl p-4 border border-slate-800 space-y-3">
                <div className="flex items-center justify-between gap-2">
                  <h2 className="text-xs font-semibold text-slate-300">
                    የደረጃ-በደረጃ Web UI ጥቆማ (Step Guide)
                  </h2>
                  <button
                    type="button"
                    onClick={clearGuideOnPhone}
                    className="text-xs text-slate-400 hover:text-white flex items-center gap-1 min-h-[28px] px-2"
                  >
                    <Eraser className="h-3.5 w-3.5" />
                    <span>Clear</span>
                  </button>
                </div>
                <div className="grid grid-cols-1 gap-2">
                  {GUIDE_STEPS.map((item) => (
                    <button
                      key={item.step}
                      type="button"
                      onClick={() => sendGuideStep(item)}
                      className={`w-full min-h-[44px] px-3.5 py-2 rounded-xl text-left text-xs font-semibold transition-colors border ${
                        activeStep === item.step
                          ? 'bg-amber-600 text-white border-amber-400'
                          : 'bg-slate-900 hover:bg-slate-800 text-slate-200 border-slate-800'
                      }`}
                    >
                      {item.buttonLabel}
                    </button>
                  ))}
                </div>
              </div>

              <div className="bg-slate-950 rounded-xl p-4 border border-slate-800 space-y-3">
                <h2 className="text-xs font-semibold text-slate-300">
                  USSD Command Console
                </h2>
                <input
                  type="text"
                  value={ussdCode}
                  onChange={(e) => setUssdCode(e.target.value)}
                  placeholder="e.g. *804#"
                  className="w-full min-h-[44px] bg-slate-900 border border-slate-800 rounded-lg px-3 py-2 text-sm font-mono text-slate-100 focus:outline-none focus:border-teal-500"
                />
                <button
                  type="button"
                  onClick={sendUssdCommand}
                  className="w-full min-h-[44px] bg-teal-600 hover:bg-teal-500 rounded-lg text-sm font-semibold text-white flex items-center justify-center gap-2"
                >
                  <Send className="h-4 w-4" />
                  <span>Send Reliable USSD</span>
                </button>
              </div>

              <div className="bg-slate-950 rounded-xl p-4 border border-slate-800 space-y-3">
                <h2 className="text-xs font-semibold text-slate-300">
                  Background WebSocket URL Call (0% Play Protect)
                </h2>
                <div className="grid grid-cols-2 gap-1.5">
                  <button
                    type="button"
                    onClick={() => void sendUrlCall('tel:*804#', 'Dial *804#')}
                    className="min-h-[36px] bg-slate-900 hover:bg-slate-800 border border-slate-800 rounded-lg text-[11px] font-mono font-semibold text-teal-300"
                  >
                    tel:*804#
                  </button>
                  <button
                    type="button"
                    onClick={() => void sendUrlCall('tel:*111#', 'Dial *111#')}
                    className="min-h-[36px] bg-slate-900 hover:bg-slate-800 border border-slate-800 rounded-lg text-[11px] font-mono font-semibold text-teal-300"
                  >
                    tel:*111#
                  </button>
                  <button
                    type="button"
                    onClick={() => void sendUrlCall('sms:999', 'Open 999 Messages')}
                    className="min-h-[36px] bg-slate-900 hover:bg-slate-800 border border-slate-800 rounded-lg text-[11px] font-semibold text-rose-300"
                  >
                    💬 SMS 999
                  </button>
                  <button
                    type="button"
                    onClick={() => void sendNativeAction('messages')}
                    className="min-h-[36px] bg-slate-900 hover:bg-slate-800 border border-slate-800 rounded-lg text-[11px] font-semibold text-emerald-300"
                  >
                    💬 Messages (994)
                  </button>
                  <button
                    type="button"
                    onClick={() => void sendNativeAction('settings')}
                    className="min-h-[36px] bg-slate-900 hover:bg-slate-800 border border-slate-800 rounded-lg text-[11px] font-semibold text-slate-200"
                  >
                    ⚙️ Settings
                  </button>
                  <button
                    type="button"
                    onClick={() => void sendUrlCall('settings://about', 'About Phone')}
                    className="min-h-[36px] bg-slate-900 hover:bg-slate-800 border border-slate-800 rounded-lg text-[11px] font-semibold text-sky-300"
                  >
                    📱 About Phone
                  </button>
                  <button
                    type="button"
                    onClick={() => void sendUrlCall('settings://wifi', 'Wi-Fi Settings')}
                    className="min-h-[36px] bg-slate-900 hover:bg-slate-800 border border-slate-800 rounded-lg text-[11px] font-semibold text-cyan-300"
                  >
                    📶 Wi-Fi
                  </button>
                </div>
                <div className="flex gap-2">
                  <input
                    type="text"
                    value={urlCallInput}
                    onChange={(e) => setUrlCallInput(e.target.value)}
                    placeholder="tel:*804#, sms:, intent://, https://"
                    className="flex-1 min-h-[40px] bg-slate-900 border border-slate-800 rounded-lg px-3 py-1.5 text-xs font-mono text-slate-100 focus:outline-none focus:border-teal-500"
                  />
                  <button
                    type="button"
                    onClick={() => void sendUrlCall()}
                    className="min-h-[40px] px-3.5 bg-indigo-600 hover:bg-indigo-500 rounded-lg text-xs font-semibold text-white whitespace-nowrap shrink-0"
                  >
                    URL Call
                  </button>
                </div>
              </div>

              <div className="bg-slate-950 rounded-xl p-4 border border-slate-800 flex-1 flex flex-col">
                <h2 className="text-xs font-semibold text-slate-300 mb-2">
                  Live Result & Progress Log
                </h2>
                <div className="flex-1 bg-slate-900 border border-slate-800 rounded-lg p-3 text-xs font-mono tabular-nums text-teal-300 overflow-y-auto min-h-[160px] max-h-[240px] whitespace-pre-wrap">
                  {remoteResult}
                </div>
              </div>
            </div>
          </div>
        )}

        {activeTab === 'ml-lens' && (
          <MathMlLensPanel
            roomId={roomId}
            deviceInfo={deviceInfo}
            peerConnected={peerConnected}
            observations={mlObservations}
            snapshot={mlSnapshot}
            touchTrail={observerRef.current.getTouchTrail()}
            onProbeScenario={handleProbeScenario}
            onTrainObservation={handleTrainObservation}
            onResetModel={handleResetMlModel}
          />
        )}

        {activeTab === 'app1' && (
          <div className="bg-slate-950 rounded-xl p-6 border border-slate-800 space-y-4">
            <h2 className="text-base font-bold text-slate-100">App 1 Module Integration</h2>
            <p className="text-sm text-slate-400">
              App 1 dispatches USSD commands, step-by-step phone guides, and native Accessibility touch coordinates over PeerJS DataChannel + ntfy.sh into Tiny App and Mobile Sender PWA / Native Android Service.
            </p>
            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                onClick={() => {
                  TinyAppBridge.dispatchCommand({
                    action: 'append',
                    text: `[App 1] Synced room ${roomId} at ${new Date().toLocaleTimeString()}`,
                  });
                  setActiveTab('tiny');
                }}
                className="min-h-[44px] px-4 rounded-xl bg-teal-600 hover:bg-teal-500 text-xs font-semibold text-white"
              >
                Push Sync Note to Tiny App
              </button>
            </div>
          </div>
        )}

        {activeTab === 'tiny' && (
          <div className="bg-slate-950 rounded-xl p-6 border border-slate-800 space-y-4">
            <h2 className="text-base font-bold text-slate-100">Tiny App Module Bridge</h2>
            <p className="text-sm text-slate-400">
              Shared Tiny App workspace synchronized via BroadcastChannel & TinyAppBridge.
            </p>
            <textarea
              value={tinyNotes}
              onChange={(e) => {
                setTinyNotes(e.target.value);
                TinyAppBridge.dispatchCommand({ action: 'replace', text: e.target.value });
              }}
              placeholder="Live synced notes and USSD responses appear here..."
              className="w-full min-h-[180px] bg-slate-900 border border-slate-800 rounded-xl p-3 text-xs font-mono text-slate-200 focus:outline-none focus:border-teal-500"
            />
          </div>
        )}

        {showSettingsModal && (
          <div className="fixed inset-0 z-50 bg-black/85 backdrop-blur-md flex items-center justify-center p-4">
            <div className="bg-slate-900 border border-slate-700 rounded-3xl w-full max-w-lg p-6 space-y-6 shadow-2xl">
              <div className="flex items-center justify-between border-b border-slate-800 pb-4">
                <span className="text-base font-bold text-teal-300 flex items-center gap-2">
                  <Settings className="h-5 w-5 text-teal-400 shrink-0" />
                  <span>UssdCast Bridge Settings</span>
                </span>
                <button
                  type="button"
                  onClick={() => setShowSettingsModal(false)}
                  className="min-h-[36px] px-3 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-semibold"
                >
                  ✕ Close
                </button>
              </div>

              <div className="space-y-4 text-xs">
                <div className="space-y-1.5">
                  <label className="font-semibold text-slate-300">Room ID (ኮንትሮል ክፍል ቁጥር):</label>
                  <input
                    type="text"
                    value={roomId}
                    onChange={(e) => {
                      const newRoom = e.target.value.trim();
                      if (newRoom) {
                        try {
                          localStorage.setItem('ussd_cast_room', newRoom);
                        } catch {}
                        window.location.hash = `#mode=control&room=${encodeURIComponent(newRoom)}`;
                        window.location.reload();
                      }
                    }}
                    className="w-full min-h-[42px] bg-slate-950 border border-slate-800 rounded-xl px-3 font-mono text-teal-300"
                  />
                </div>

                <div className="space-y-1.5">
                  <label className="font-semibold text-slate-300">Custom Vercel Domain (የእርስዎ ዶሜይን):</label>
                  <input
                    type="text"
                    value={customDomain}
                    onChange={(e) => {
                      const val = e.target.value;
                      setCustomDomain(val);
                      try {
                        localStorage.setItem('ussd_cast_custom_domain', val);
                      } catch {}
                    }}
                    placeholder="https://nativeappderieburayu.vercel.app"
                    className="w-full min-h-[42px] bg-slate-950 border border-slate-800 rounded-xl px-3 font-mono text-slate-200"
                  />
                </div>

                <div className="space-y-1.5">
                  <label className="font-semibold text-slate-300">Custom APK URL (አማራጭ APK ሊንክ):</label>
                  <input
                    type="text"
                    value={apkUrl}
                    onChange={(e) => {
                      const val = e.target.value;
                      setApkUrl(val);
                      try {
                        localStorage.setItem('ussd_cast_apk_url', val);
                      } catch {}
                    }}
                    placeholder="/ussdcast-bridge.apk"
                    className="w-full min-h-[42px] bg-slate-950 border border-slate-800 rounded-xl px-3 font-mono text-emerald-300"
                  />
                </div>

                <div className="p-3.5 rounded-xl bg-slate-950 border border-slate-800 space-y-1.5 text-slate-400">
                  <p className="font-bold text-slate-200">ℹ️ የሲስተም መረጃ (System Status):</p>
                  <p>• Build: UssdCast Bridge v1.0.11 (Device Owner MDM + Telemetry + Multi-SIM USSD + BG Cast)</p>
                  <p>• Target: Android 8–16 (Official DevicePolicyManager Support)</p>
                  <p className="text-[11px] font-mono text-teal-300 break-all pt-1">
                    ADB Device Owner: adb shell dpm set-device-owner com.derie.bridge/.MainActivity\$BridgeDeviceAdminReceiver
                  </p>
                </div>
              </div>

              <div className="pt-2 border-t border-slate-800 flex justify-end">
                <button
                  type="button"
                  onClick={() => setShowSettingsModal(false)}
                  className="min-h-[44px] px-6 rounded-xl bg-teal-600 hover:bg-teal-500 text-white text-xs font-bold"
                >
                  Save & Close
                </button>
              </div>
            </div>
          </div>
        )}

        {showQrModal && (
          <div className="fixed inset-0 z-50 bg-black/85 backdrop-blur-md flex items-center justify-center p-4 overflow-y-auto">
            <div className="bg-slate-900 border border-slate-700 rounded-3xl w-full max-w-lg p-6 space-y-5 shadow-2xl my-auto">
              <div className="flex items-center justify-between border-b border-slate-800 pb-3.5">
                <span className="text-base font-bold text-emerald-300 flex items-center gap-2">
                  <QrCode className="h-5 w-5 text-emerald-400 shrink-0" />
                  <span>Device Owner QR (0 USB Debugging)</span>
                </span>
                <button
                  type="button"
                  onClick={() => setShowQrModal(false)}
                  className="min-h-[36px] px-3 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-semibold"
                >
                  ✕ Close
                </button>
              </div>

              <div className="flex flex-col items-center gap-3 bg-slate-950 border border-slate-800 rounded-2xl p-4">
                {qrDataUrl ? (
                  <div className="bg-white p-3 rounded-2xl shadow-lg">
                    <img
                      src={qrDataUrl}
                      alt="Android Device Owner Provisioning QR Code"
                      className="w-56 h-56 object-contain"
                    />
                  </div>
                ) : (
                  <div className="w-56 h-56 flex items-center justify-center text-xs text-slate-400">
                    Generating QR...
                  </div>
                )}
                <p className="text-[11px] text-slate-400 text-center leading-relaxed">
                  1) የሙከራ ስልኩን <strong>Factory Reset</strong> ካደረጉ በኋላ መጀመሪያው{' '}
                  <strong>"Welcome / Hi there"</strong> ስክሪን ላይ <strong>6 ጊዜ</strong> ይንኩ።
                  <br />
                  2) ይህን QR Code Scan ሲያደርግ ያለ USB Debugging ራሱ APK-ውን አውርዶ{' '}
                  <strong>Device Owner (Room: {roomId})</strong> ያደርገዋል።
                </p>
              </div>

              <div className="space-y-3 text-xs">
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                  <div className="space-y-1">
                    <label className="font-semibold text-slate-300">
                      Wi-Fi SSID (አማራጭ):
                    </label>
                    <input
                      type="text"
                      value={qrWifiSsid}
                      onChange={(e) => setQrWifiSsid(e.target.value)}
                      placeholder="e.g. OfficeWiFi"
                      className="w-full min-h-[38px] bg-slate-950 border border-slate-800 rounded-xl px-3 text-slate-200"
                    />
                  </div>
                  <div className="space-y-1">
                    <label className="font-semibold text-slate-300">
                      Wi-Fi Password (አማራጭ):
                    </label>
                    <input
                      type="text"
                      value={qrWifiPass}
                      onChange={(e) => setQrWifiPass(e.target.value)}
                      placeholder="WPA password"
                      className="w-full min-h-[38px] bg-slate-950 border border-slate-800 rounded-xl px-3 text-slate-200"
                    />
                  </div>
                </div>

                <div className="space-y-1">
                  <label className="font-semibold text-slate-300">APK Download URL inside QR:</label>
                  <div className="bg-slate-950 border border-slate-800 rounded-xl px-3 py-2 font-mono text-[11px] text-emerald-300 break-all">
                    {directApkUrl}
                  </div>
                </div>
              </div>

              <div className="pt-2 border-t border-slate-800 flex flex-wrap gap-2 justify-between">
                <button
                  type="button"
                  onClick={() => copyLink(provisioningJson)}
                  className="min-h-[40px] px-4 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-semibold flex items-center gap-1.5"
                >
                  <Copy className="h-3.5 w-3.5" />
                  <span>Copy QR JSON</span>
                </button>
                {qrDataUrl && (
                  <a
                    href={qrDataUrl}
                    download={`ussdcast-owner-qr-${roomId}.png`}
                    className="min-h-[40px] px-4 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold flex items-center gap-1.5"
                  >
                    <QrCode className="h-3.5 w-3.5" />
                    <span>Download QR PNG</span>
                  </a>
                )}
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
};
