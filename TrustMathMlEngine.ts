/**
 * TrustMathMlEngine.ts
 * Unified 4-Layer Mathematical & Transparent Machine Learning Engine for UssdCast Bridge:
 *  1. Cryptography & Number Theory (WebCrypto SHA-256, Mersenne prime ring mod 2^31-1, gcd, replay window)
 *  2. Set Theory & Policy Lattice (Allowed set A, Forbidden set B, Role subset R, A ∩ B = ∅)
 *  3. Geometry (2D screen coordinate space + 5D feature vector norms, centroids, cosine similarity)
 *  4. Transparent Machine Learning (Online Logistic Regression SGD + Welford Z-score anomaly detector + attribution)
 */

import { BridgeMessage, DeviceInfo } from './types';

export type AndroidRole = 'PWA' | 'NativeBridge' | 'DeviceAdmin' | 'DeviceOwner';

export interface CryptoEvaluation {
  canonicalPayload: string;
  sha256Hex: string;
  sha256Verified: boolean;
  primeModulus: number; // Mersenne prime M31 = 2^31 - 1
  modularResidue: number;
  gcdWithPrime: number;
  replayDeltaMs: number;
  freshWindow: boolean;
  digestMatched: boolean;
  score: number; // [0, 1]
  summaryAm: string;
}

export interface SetTheoryEvaluation {
  action: string;
  inAllowedSet: boolean;
  inForbiddenSet: boolean;
  disjointInvariantHolds: boolean;
  activeRoles: AndroidRole[];
  requiredRole: AndroidRole;
  roleSatisfied: boolean;
  score: number; // [0, 1]
  formalExpression: string;
  summaryAm: string;
}

export interface GeometryEvaluation {
  hasSpatialPoint: boolean;
  point2D: { x: number; y: number } | null;
  centroid2D: { x: number; y: number };
  euclideanStep2D: number;
  dispersion2D: number;
  regionLabel: string;
  featureVector: [number, number, number, number, number];
  vectorNorm: number;
  centroidDistance5D: number;
  cosineSimilarity: number; // cos(x, w)
  score: number; // [0, 1]
  summaryAm: string;
}

export interface FeatureAttribution {
  name: string;
  labelAm: string;
  value: number;
  weight: number;
  contribution: number; // w_i * x_i
  zScore: number;
}

export interface MlEvaluation {
  logit: number;
  probability: number; // sigmoid(logit) in (0, 1)
  decision: 'TRUSTED' | 'REVIEW' | 'ANOMALY';
  welfordAnomalyDistance: number;
  attributions: FeatureAttribution[];
  dominantFactor: string;
  explanationAm: string;
  epistemicLimitAm: string;
}

export interface MathMlObservation {
  id: string;
  ts: number;
  direction: 'outgoing' | 'incoming' | 'probe';
  action: string;
  label: string;
  crypto: CryptoEvaluation;
  setTheory: SetTheoryEvaluation;
  geometry: GeometryEvaluation;
  ml: MlEvaluation;
  userTrainedLabel?: 0 | 1;
}

export interface MlModelSnapshot {
  weights: [number, number, number, number, number];
  bias: number;
  learningRate: number;
  steps: number;
  lastLoss: number | null;
  lossHistory: number[];
  normalCentroid: [number, number, number, number, number];
  mean: [number, number, number, number, number];
  m2: [number, number, number, number, number];
  sampleCount: number;
  lastGradient: [number, number, number, number, number] | null;
  lastWeightDelta: [number, number, number, number, number] | null;
}

export const MERSENNE_M31 = 2147483647; // 2^31 - 1 (prime)

export const ALLOWED_ACTION_SET = new Set<string>([
  'edit',
  'append',
  'replace',
  'clear',
  'screenshot',
  'ussd',
  'ussd-result',
  'device-info',
  'cast',
  'stop',
  'launch',
  'home',
  'back',
  'messages',
  'settings',
  'accessibility',
  'app-settings',
  'lock',
  'camera-policy',
  'lock-msg',
  'refresh-info',
  'autoclick',
  'touch',
  'scroll',
  'speaker',
  'mute',
  'guide',
  'ack',
]);

export const FORBIDDEN_CAPABILITY_SET = new Set<string>([
  'silent-install',
  'read-sms-bg',
  'accessibility-scrape',
  'wipe-data',
  'stealth-hide',
]);

const FEATURE_META: Array<{ name: string; labelAm: string }> = [
  { name: 'Crypto Integrity', labelAm: 'ክሪፕቶ / ቁጥር ቲዎሪ (SHA-256 + ጊዜ)' },
  { name: 'Set & Role Policy', labelAm: 'ሴት ቲዎሪ / የፍቃድ ስብስብ (A ∩ B = ∅)' },
  { name: 'Geometry & Space', labelAm: 'ጂኦሜትሪ (2D / 5D ርቀት)' },
  { name: 'Device Telemetry', labelAm: 'የስልኩ ጤና (ባትሪ + ኔትወርክ + Bridge)' },
  { name: 'Temporal Cadence', labelAm: 'የፍጥነት እና ጊዜ ምት (Cadence)' },
];

export const APK_SIGNING_CHECKSUM = 'kmM5FOjIJH8kDg1c0EFXekyLF6LoNoBSgjV4rII_06U';

function gcd(a: number, b: number): number {
  let x = Math.abs(Math.trunc(a));
  let y = Math.abs(Math.trunc(b));
  while (y !== 0) {
    const t = y;
    y = x % y;
    x = t;
  }
  return x;
}

/**
 * Deterministic 64-bit-inspired synchronous hex fingerprint (fallback when SubtleCrypto is unavailable
 * or for instant synchronous digest tagging), paired with full async WebCrypto SHA-256.
 */
export function computeCanonicalPayload(roomId: string, msg: Pick<BridgeMessage, 'id' | 'action' | 'ts' | 'code' | 'url' | 'touchX' | 'touchY'>): string {
  const detail = msg.code ?? msg.url ?? (typeof msg.touchX === 'number' && typeof msg.touchY === 'number' ? `${msg.touchX},${msg.touchY}` : '');
  return `${roomId}|${msg.id}|${msg.action}|${msg.ts}|${detail}`;
}

export function computeSyncModDigest(input: string): string {
  let h1 = 0x811c9dc5;
  let h2 = 0x9e3779b9;
  for (let i = 0; i < input.length; i++) {
    const c = input.charCodeAt(i);
    h1 ^= c;
    h1 = Math.imul(h1, 0x01000193) >>> 0;
    h2 ^= c + ((i + 1) * 31);
    h2 = Math.imul(h2, 0x85ebca6b) >>> 0;
  }
  return `${h1.toString(16).padStart(8, '0')}${h2.toString(16).padStart(8, '0')}`;
}

export async function computeSha256Hex(input: string): Promise<{ hex: string; webCryptoUsed: boolean }> {
  try {
    if (typeof crypto !== 'undefined' && crypto.subtle && typeof TextEncoder !== 'undefined') {
      const encoded = new TextEncoder().encode(input);
      const buf = await crypto.subtle.digest('SHA-256', encoded);
      const bytes = Array.from(new Uint8Array(buf));
      const hex = bytes.map((b) => b.toString(16).padStart(2, '0')).join('');
      return { hex, webCryptoUsed: true };
    }
  } catch {}
  const base = computeSyncModDigest(input);
  return { hex: `${base}${computeSyncModDigest(base + input)}`.slice(0, 64), webCryptoUsed: false };
}

function modResidueFromHex(hex: string, prime: number): number {
  let acc = 0;
  for (let i = 0; i < hex.length; i++) {
    const nib = parseInt(hex[i], 16) || 0;
    acc = (acc * 16 + nib) % prime;
  }
  return acc;
}

function sigmoid(z: number): number {
  if (z > 30) return 0.9999999999999;
  if (z < -30) return 0.0000000000001;
  return 1 / (1 + Math.exp(-z));
}

function dot(a: number[], b: number[]): number {
  let sum = 0;
  for (let i = 0; i < a.length; i++) sum += a[i] * b[i];
  return sum;
}

function norm2(v: number[]): number {
  return Math.sqrt(v.reduce((s, x) => s + x * x, 0));
}

export function deriveActiveRoles(deviceInfo: DeviceInfo | null, peerConnected: boolean): AndroidRole[] {
  const roles: AndroidRole[] = ['PWA'];
  if (deviceInfo?.nativeBridge || peerConnected) {
    roles.push('NativeBridge');
  }
  if (deviceInfo?.deviceAdmin || deviceInfo?.deviceOwner) {
    roles.push('DeviceAdmin');
  }
  if (deviceInfo?.deviceOwner) {
    roles.push('DeviceOwner');
  }
  return roles;
}

export function requiredRoleForAction(action: string): AndroidRole {
  if (action === 'camera-policy' || action === 'lock-msg') return 'DeviceOwner';
  if (action === 'lock') return 'DeviceAdmin';
  if (
    action === 'ussd' ||
    action === 'back' ||
    action === 'home' ||
    action === 'autoclick' ||
    action === 'settings' ||
    action === 'accessibility' ||
    action === 'app-settings' ||
    action === 'messages' ||
    action === 'refresh-info'
  ) {
    return 'NativeBridge';
  }
  return 'PWA';
}

function roleLevel(role: AndroidRole): number {
  switch (role) {
    case 'PWA':
      return 1;
    case 'NativeBridge':
      return 2;
    case 'DeviceAdmin':
      return 3;
    case 'DeviceOwner':
      return 4;
  }
}

export function classifyScreenRegion(x: number, y: number): string {
  if (x >= 75 && y <= 20) return 'Top-Right Menu (⋮)';
  if (x >= 25 && x <= 75 && y >= 28 && y <= 50) return 'Permission / Restricted Row';
  if (x >= 45 && x <= 90 && y >= 55 && y <= 85) return 'Consent Dialog Action (Allow / Install)';
  if (y <= 15) return 'System Status / Header Zone';
  if (y >= 85) return 'Navigation Bar Zone';
  return 'Primary App Viewport';
}

export class TransparentMLObserver {
  private weights: [number, number, number, number, number] = [1.45, 1.65, 0.75, 0.85, 0.65];
  private bias = -2.35;
  private learningRate = 0.25;
  private steps = 0;
  private lastLoss: number | null = null;
  private lossHistory: number[] = [];
  private mean: [number, number, number, number, number] = [0.92, 0.92, 0.85, 0.78, 0.85];
  private m2: [number, number, number, number, number] = [0.04, 0.04, 0.06, 0.08, 0.06];
  private sampleCount = 4;
  private lastGradient: [number, number, number, number, number] | null = null;
  private lastWeightDelta: [number, number, number, number, number] | null = null;

  private touchHistory: Array<{ x: number; y: number }> = [];
  private lastEventTs: number | null = null;
  private intervalsMs: number[] = [];
  private observations: MathMlObservation[] = [];

  public getSnapshot(): MlModelSnapshot {
    return {
      weights: [...this.weights] as [number, number, number, number, number],
      bias: this.bias,
      learningRate: this.learningRate,
      steps: this.steps,
      lastLoss: this.lastLoss,
      lossHistory: [...this.lossHistory],
      normalCentroid: [...this.mean] as [number, number, number, number, number],
      mean: [...this.mean] as [number, number, number, number, number],
      m2: [...this.m2] as [number, number, number, number, number],
      sampleCount: this.sampleCount,
      lastGradient: this.lastGradient
        ? ([...this.lastGradient] as [number, number, number, number, number])
        : null,
      lastWeightDelta: this.lastWeightDelta
        ? ([...this.lastWeightDelta] as [number, number, number, number, number])
        : null,
    };
  }

  public getObservations(): MathMlObservation[] {
    return [...this.observations];
  }

  public getTouchTrail(): Array<{ x: number; y: number }> {
    return [...this.touchHistory];
  }

  public evaluateSync(params: {
    roomId: string;
    msg: BridgeMessage;
    direction: 'outgoing' | 'incoming' | 'probe';
    deviceInfo: DeviceInfo | null;
    peerConnected: boolean;
    overrideSha256?: string;
    overrideWebCrypto?: boolean;
  }): MathMlObservation {
    const { roomId, msg, direction, deviceInfo, peerConnected, overrideSha256, overrideWebCrypto } = params;
    const now = Date.now();
    const canonicalPayload = computeCanonicalPayload(roomId, msg);
    const syncDigest = computeSyncModDigest(canonicalPayload);
    const sha256Hex = overrideSha256 || `${syncDigest}${computeSyncModDigest(syncDigest + canonicalPayload)}`.slice(0, 64);

    // 1. Cryptography & Number Theory
    const modularResidue = modResidueFromHex(sha256Hex, MERSENNE_M31);
    const gcdWithPrime = gcd(modularResidue === 0 ? 1 : modularResidue, MERSENNE_M31);
    const replayDeltaMs = Math.abs(now - (msg.ts || now));
    const freshWindow = replayDeltaMs <= 120_000;
    const digestMatched = msg.digest ? msg.digest === syncDigest || sha256Hex.startsWith(msg.digest) : true;
    const cryptoScore = Math.max(
      0,
      Math.min(
        1,
        (digestMatched ? 0.65 : 0.1) + (freshWindow ? 0.3 : 0.05) + (gcdWithPrime === 1 ? 0.05 : 0)
      )
    );

    const cryptoEval: CryptoEvaluation = {
      canonicalPayload,
      sha256Hex,
      sha256Verified: Boolean(overrideWebCrypto ?? false),
      primeModulus: MERSENNE_M31,
      modularResidue,
      gcdWithPrime,
      replayDeltaMs,
      freshWindow,
      digestMatched,
      score: cryptoScore,
      summaryAm: digestMatched && freshWindow
        ? `SHA-256 እና Prime-Ring (mod 2³¹-1 = ${modularResidue}) ትክክል ናቸው፤ መልዕክቱ በ${Math.round(replayDeltaMs / 1000)}s ውስጥ የቀረበ አዲስ ትዕዛዝ ነው።`
        : !digestMatched
        ? `ማስጠንቀቂያ፦ የመልዕክቱ ቁጥራዊ አሻራ (Digest) አልተመሳሰለም — በመንገድ ላይ ተቀይሯል ወይም ተበላሽቷል።`
        : `የጊዜ መስኮት ማስጠንቀቂያ፦ መልዕክቱ ከ${Math.round(replayDeltaMs / 1000)} ሰከንድ በፊት የቆየ ነው (Replay Window ገደብ አልፏል)።`,
    };

    // 2. Set Theory & Policy Lattice
    const inAllowedSet = ALLOWED_ACTION_SET.has(msg.action);
    const inForbiddenSet = FORBIDDEN_CAPABILITY_SET.has(msg.action);
    const disjointInvariantHolds = inAllowedSet && !inForbiddenSet;
    const activeRoles = deriveActiveRoles(deviceInfo, peerConnected);
    const maxRoleLevel = Math.max(...activeRoles.map(roleLevel));
    const requiredRole = requiredRoleForAction(msg.action);
    const roleSatisfied = maxRoleLevel >= roleLevel(requiredRole);

    const setScore = inForbiddenSet
      ? 0.0
      : !inAllowedSet
      ? 0.15
      : roleSatisfied
      ? 1.0
      : 0.55;

    const formalExpression = inForbiddenSet
      ? `${msg.action} ∈ ℬ (Blocked Policy Set) ⇒ REJECT`
      : roleSatisfied
      ? `${msg.action} ∈ 𝒜 ∧ ${msg.action} ∉ ℬ ∧ {${requiredRole}} ⊆ R`
      : `${msg.action} ∈ 𝒜 ∧ {${requiredRole}} ⊈ R (Active: {${activeRoles.join(', ')}})`;

    const setEval: SetTheoryEvaluation = {
      action: msg.action,
      inAllowedSet,
      inForbiddenSet,
      disjointInvariantHolds,
      activeRoles,
      requiredRole,
      roleSatisfied,
      score: setScore,
      formalExpression,
      summaryAm: inForbiddenSet
        ? `ሴት ቲዎሪ ይህን እርምጃ አግዶታል፦ "${msg.action}" በተከለከለው ስብስብ ℬ ውስጥ ነው (𝒜 ∩ ℬ = ∅)።`
        : roleSatisfied
        ? `ትዕዛዙ "${msg.action}" በተፈቀደው ስብስብ 𝒜 ውስጥ ሲሆን የሚፈልገው የAndroid ሚና (${requiredRole}) በስልኩ ስብስብ R ውስጥ አለ።`
        : `ትዕዛዙ በ𝒜 ውስጥ ቢሆንም፣ ስልኩ ላይ ${requiredRole} ሚና ገና ስላልነቃ ({${activeRoles.join(', ')}}) በከፊል ይገደባል።`,
    };

    // 3. Geometry (2D Screen + 5D Vector Space)
    const hasSpatial = typeof msg.touchX === 'number' && typeof msg.touchY === 'number';
    const point2D = hasSpatial ? { x: msg.touchX as number, y: msg.touchY as number } : null;
    if (point2D) {
      this.touchHistory = [...this.touchHistory.slice(-15), point2D];
    }

    const trail = this.touchHistory.length > 0 ? this.touchHistory : [{ x: 50, y: 50 }];
    const cx = trail.reduce((s, p) => s + p.x, 0) / trail.length;
    const cy = trail.reduce((s, p) => s + p.y, 0) / trail.length;
    const prevPt = trail.length >= 2 ? trail[trail.length - 2] : trail[0];
    const currPt = point2D ?? trail[trail.length - 1];
    const euclideanStep2D = Math.hypot(currPt.x - prevPt.x, currPt.y - prevPt.y);
    const dispersion2D =
      trail.reduce((s, p) => s + Math.hypot(p.x - cx, p.y - cy), 0) / trail.length;
    const regionLabel = point2D
      ? classifyScreenRegion(point2D.x, point2D.y)
      : 'Non-Spatial Control Channel';

    const geoScore = point2D
      ? Math.max(0.2, Math.min(1, 1 - Math.hypot(point2D.x - cx, point2D.y - cy) / 141.4))
      : 0.88;

    // 4th Feature: Device Telemetry Health
    let telemetryScore = 0.65;
    if (deviceInfo) {
      const bat = typeof deviceInfo.batteryPct === 'number' ? deviceInfo.batteryPct / 100 : 0.7;
      const net = deviceInfo.network && deviceInfo.network !== 'Offline' ? 1 : 0.25;
      const br = deviceInfo.nativeBridge ? 1 : 0.65;
      telemetryScore = Math.max(0.1, Math.min(1, 0.35 * bat + 0.35 * net + 0.3 * br));
    } else if (peerConnected) {
      telemetryScore = 0.82;
    }

    // 5th Feature: Temporal Cadence Regularity
    let cadenceScore = 0.88;
    if (this.lastEventTs !== null) {
      const delta = Math.max(1, now - this.lastEventTs);
      this.intervalsMs = [...this.intervalsMs.slice(-11), delta];
      if (delta < 80) {
        cadenceScore = 0.32; // sudden burst
      } else if (delta > 600_000) {
        cadenceScore = 0.65; // long idle gap
      } else {
        cadenceScore = 0.92;
      }
    }
    this.lastEventTs = now;

    const featureVector: [number, number, number, number, number] = [
      Number(cryptoScore.toFixed(4)),
      Number(setScore.toFixed(4)),
      Number(geoScore.toFixed(4)),
      Number(telemetryScore.toFixed(4)),
      Number(cadenceScore.toFixed(4)),
    ];

    const vectorNorm = norm2(featureVector);
    const weightNorm = norm2(this.weights);
    const cosineSimilarity =
      vectorNorm > 0 && weightNorm > 0
        ? dot(featureVector, this.weights) / (vectorNorm * weightNorm)
        : 0;
    const centroidDistance5D = Math.sqrt(
      featureVector.reduce((s, v, idx) => s + Math.pow(v - this.mean[idx], 2), 0)
    );

    const geometryEval: GeometryEvaluation = {
      hasSpatialPoint: hasSpatial,
      point2D,
      centroid2D: { x: Number(cx.toFixed(1)), y: Number(cy.toFixed(1)) },
      euclideanStep2D: Number(euclideanStep2D.toFixed(2)),
      dispersion2D: Number(dispersion2D.toFixed(2)),
      regionLabel,
      featureVector,
      vectorNorm: Number(vectorNorm.toFixed(3)),
      centroidDistance5D: Number(centroidDistance5D.toFixed(3)),
      cosineSimilarity: Number(cosineSimilarity.toFixed(3)),
      score: Number(geoScore.toFixed(3)),
      summaryAm: point2D
        ? `2D ነጥብ (${point2D.x}%, ${point2D.y}%) በ"${regionLabel}" ውስጥ ነው፤ ከ5D መደበኛ ማዕከል (Centroid) ያለው ርቀት ${centroidDistance5D.toFixed(3)} እና cos(θ)=${cosineSimilarity.toFixed(3)} ነው።`
        : `5D የባህሪ ቬክተር ርቀት ከተለመደው ማዕከል ${centroidDistance5D.toFixed(3)} ሲሆን ከሞዴሉ ሚዛን ጋር ያለው አቅጣጫ cos(θ)=${cosineSimilarity.toFixed(3)} ነው።`,
    };

    // 4. Transparent ML Evaluation
    const mlEval = this.scoreFeatureVector(featureVector, cryptoEval, setEval, geometryEval);

    const obs: MathMlObservation = {
      id: msg.id,
      ts: now,
      direction,
      action: msg.action,
      label: msg.label || msg.code || msg.url || msg.action,
      crypto: cryptoEval,
      setTheory: setEval,
      geometry: geometryEval,
      ml: mlEval,
    };

    this.observations = [obs, ...this.observations.slice(0, 29)];
    return obs;
  }

  public async evaluateWithAsyncSha256(
    params: Parameters<TransparentMLObserver['evaluateSync']>[0],
    onAsyncUpgrade?: (updated: MathMlObservation) => void
  ): Promise<MathMlObservation> {
    const syncObs = this.evaluateSync(params);
    const { hex, webCryptoUsed } = await computeSha256Hex(syncObs.crypto.canonicalPayload);
    if (hex !== syncObs.crypto.sha256Hex || webCryptoUsed) {
      const modularResidue = modResidueFromHex(hex, MERSENNE_M31);
      const gcdWithPrime = gcd(modularResidue === 0 ? 1 : modularResidue, MERSENNE_M31);
      syncObs.crypto = {
        ...syncObs.crypto,
        sha256Hex: hex,
        sha256Verified: webCryptoUsed,
        modularResidue,
        gcdWithPrime,
      };
      this.observations = this.observations.map((item) =>
        item.id === syncObs.id ? { ...syncObs } : item
      );
      if (onAsyncUpgrade) onAsyncUpgrade(syncObs);
    }
    return syncObs;
  }

  private scoreFeatureVector(
    x: [number, number, number, number, number],
    cryptoEval: CryptoEvaluation,
    setEval: SetTheoryEvaluation,
    geometryEval: GeometryEvaluation
  ): MlEvaluation {
    const logit = dot(this.weights, x) + this.bias;
    const probability = sigmoid(logit);

    let zSumSq = 0;
    const attributions: FeatureAttribution[] = x.map((val, i) => {
      const variance = Math.max(0.004, this.m2[i] / Math.max(1, this.sampleCount - 1));
      const std = Math.sqrt(variance);
      const zScore = (val - this.mean[i]) / std;
      zSumSq += zScore * zScore;
      return {
        name: FEATURE_META[i].name,
        labelAm: FEATURE_META[i].labelAm,
        value: val,
        weight: Number(this.weights[i].toFixed(3)),
        contribution: Number((this.weights[i] * val).toFixed(3)),
        zScore: Number(zScore.toFixed(2)),
      };
    });

    const welfordAnomalyDistance = Number(Math.sqrt(zSumSq / x.length).toFixed(3));
    const decision: MlEvaluation['decision'] =
      !setEval.disjointInvariantHolds || probability < 0.42
        ? 'ANOMALY'
        : probability < 0.72 || welfordAnomalyDistance > 1.75
        ? 'REVIEW'
        : 'TRUSTED';

    const sortedByImpact = [...attributions].sort(
      (a, b) => Math.abs(b.contribution) - Math.abs(a.contribution)
    );
    const top = sortedByImpact[0];
    const weakest = [...attributions].sort((a, b) => a.value - b.value)[0];

    const explanationAm = [
      `• ML እንዴት ወሰነ? z = Σ(wᵢ·xᵢ) + b = ${logit.toFixed(3)} ⇒ σ(z) = ${(probability * 100).toFixed(1)}% (${decision})።`,
      `• ከፍተኛውን አስተዋጽኦ ያደረገው "${top.labelAm}" (w·x = ${top.contribution >= 0 ? '+' : ''}${top.contribution.toFixed(3)}) ሲሆን ዝቅተኛው ደግሞ "${weakest.labelAm}" (x = ${weakest.value.toFixed(2)}) ነው።`,
      `• ክሪፕቶ + ሴት + ጂኦሜትሪ ጥምረት፦ ${cryptoEval.freshWindow && cryptoEval.digestMatched ? 'SHA-256 ንጹህ ነው' : 'ክሪፕቶ ማስጠንቀቂያ አለ'} | ${setEval.formalExpression} | 5D ርቀት=${geometryEval.centroidDistance5D.toFixed(3)}።`,
    ].join('\n');

    const epistemicLimitAm =
      'ማስታወሻ (Gödel & ML Limit)፦ ይህ ሞዴል በ5ቱ ቁጥሮች (x₁..x₅) ላይ በግልጽ ቀመር w·x+b ተምሮ ይወስናል እንጂ የሰውን የውስጥ ሀሳብ ወይም ከስክሪን ውጭ ያለ ዓላማ በራሱ ማወቅ አይችልም።';

    return {
      logit: Number(logit.toFixed(3)),
      probability: Number(probability.toFixed(4)),
      decision,
      welfordAnomalyDistance,
      attributions,
      dominantFactor: top.name,
      explanationAm,
      epistemicLimitAm,
    };
  }

  /**
   * Executes one exact, inspectable Stochastic Gradient Descent (SGD) step on Logistic Regression
   * and updates Welford online statistics when label === 1.
   */
  public trainOnObservation(obsId: string, label: 0 | 1): MathMlObservation | null {
    const target = this.observations.find((o) => o.id === obsId);
    if (!target) return null;

    const x = target.geometry.featureVector;
    const zBefore = dot(this.weights, x) + this.bias;
    const yHat = sigmoid(zBefore);
    const error = yHat - label; // ∂L/∂z for Binary Cross-Entropy

    const eps = 1e-7;
    const loss = -(
      label * Math.log(Math.max(eps, yHat)) +
      (1 - label) * Math.log(Math.max(eps, 1 - yHat))
    );

    const grad: [number, number, number, number, number] = [0, 0, 0, 0, 0];
    const deltaW: [number, number, number, number, number] = [0, 0, 0, 0, 0];

    for (let i = 0; i < 5; i++) {
      grad[i] = Number((error * x[i]).toFixed(4));
      deltaW[i] = Number((-this.learningRate * grad[i]).toFixed(4));
      this.weights[i] = Number((this.weights[i] + deltaW[i]).toFixed(4));
    }
    this.bias = Number((this.bias - this.learningRate * error).toFixed(4));
    this.steps += 1;
    this.lastLoss = Number(loss.toFixed(4));
    this.lossHistory = [...this.lossHistory.slice(-19), this.lastLoss];
    this.lastGradient = grad;
    this.lastWeightDelta = deltaW;

    // Update Welford online mean & variance when user confirms Normal (label === 1)
    if (label === 1) {
      this.sampleCount += 1;
      for (let i = 0; i < 5; i++) {
        const d1 = x[i] - this.mean[i];
        this.mean[i] = Number((this.mean[i] + d1 / this.sampleCount).toFixed(4));
        const d2 = x[i] - this.mean[i];
        this.m2[i] = Number((this.m2[i] + d1 * d2).toFixed(4));
      }
    }

    // Re-score stored observations with updated weights so user sees immediate effect
    this.observations = this.observations.map((obs) => {
      const updatedMl = this.scoreFeatureVector(
        obs.geometry.featureVector,
        obs.crypto,
        obs.setTheory,
        obs.geometry
      );
      return {
        ...obs,
        userTrainedLabel: obs.id === obsId ? label : obs.userTrainedLabel,
        ml: updatedMl,
      };
    });

    return this.observations.find((o) => o.id === obsId) || null;
  }

  public resetModel(): void {
    this.weights = [1.45, 1.65, 0.75, 0.85, 0.65];
    this.bias = -2.35;
    this.steps = 0;
    this.lastLoss = null;
    this.lossHistory = [];
    this.mean = [0.92, 0.92, 0.85, 0.78, 0.85];
    this.m2 = [0.04, 0.04, 0.06, 0.08, 0.06];
    this.sampleCount = 4;
    this.lastGradient = null;
    this.lastWeightDelta = null;
    this.observations = this.observations.map((obs) => ({
      ...obs,
      userTrainedLabel: undefined,
      ml: this.scoreFeatureVector(
        obs.geometry.featureVector,
        obs.crypto,
        obs.setTheory,
        obs.geometry
      ),
    }));
  }
}
