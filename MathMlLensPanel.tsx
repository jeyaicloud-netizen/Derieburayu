import React, { useMemo, useState } from 'react';
import {
  Binary,
  Compass,
  Cpu,
  Layers,
  Lock,
  RotateCcw,
  ShieldAlert,
  ShieldCheck,
} from 'lucide-react';
import {
  APK_SIGNING_CHECKSUM,
  MathMlObservation,
  MlModelSnapshot,
} from './TrustMathMlEngine';
import { DeviceInfo } from './types';

interface MathMlLensPanelProps {
  roomId: string;
  deviceInfo: DeviceInfo | null;
  peerConnected: boolean;
  observations: MathMlObservation[];
  snapshot: MlModelSnapshot;
  touchTrail: Array<{ x: number; y: number }>;
  onProbeScenario: (scenario: {
    action: string;
    label: string;
    code?: string;
    touchX?: number;
    touchY?: number;
    tsOffsetMs?: number;
    tamperDigest?: boolean;
  }) => void;
  onTrainObservation: (obsId: string, label: 0 | 1) => void;
  onResetModel: () => void;
}

export const MathMlLensPanel: React.FC<MathMlLensPanelProps> = ({
  roomId,
  deviceInfo,
  peerConnected,
  observations,
  snapshot,
  touchTrail,
  onProbeScenario,
  onTrainObservation,
  onResetModel,
}) => {
  const [selectedId, setSelectedId] = useState<string | null>(null);

  const selectedObs = useMemo(() => {
    if (observations.length === 0) return null;
    if (selectedId) {
      const found = observations.find((o) => o.id === selectedId);
      if (found) return found;
    }
    return observations[0];
  }, [observations, selectedId]);

  const radarPoints = useMemo(() => {
    if (!selectedObs) return { xPts: '', meanPts: '', axes: [] as Array<{ x2: number; y2: number; lx: number; ly: number; name: string }> };
    const cx = 110;
    const cy = 110;
    const rMax = 76;
    const labels = ['Crypto', 'Set', 'Geo', 'Health', 'Cadence'];
    const fv = selectedObs.geometry.featureVector;
    const mv = snapshot.mean;

    const toCoord = (val: number, idx: number) => {
      const angle = -Math.PI / 2 + (idx * 2 * Math.PI) / 5;
      const r = Math.max(0.08, Math.min(1, val)) * rMax;
      return {
        x: cx + r * Math.cos(angle),
        y: cy + r * Math.sin(angle),
      };
    };

    const xPts = fv
      .map((v, i) => {
        const p = toCoord(v, i);
        return `${p.x.toFixed(1)},${p.y.toFixed(1)}`;
      })
      .join(' ');
    const meanPts = mv
      .map((v, i) => {
        const p = toCoord(v, i);
        return `${p.x.toFixed(1)},${p.y.toFixed(1)}`;
      })
      .join(' ');
    const axes = labels.map((name, i) => {
      const angle = -Math.PI / 2 + (i * 2 * Math.PI) / 5;
      return {
        x2: cx + rMax * Math.cos(angle),
        y2: cy + rMax * Math.sin(angle),
        lx: cx + (rMax + 18) * Math.cos(angle),
        ly: cy + (rMax + 18) * Math.sin(angle),
        name,
      };
    });

    return { xPts, meanPts, axes };
  }, [selectedObs, snapshot.mean]);

  const lossSparkline = useMemo(() => {
    if (snapshot.lossHistory.length === 0) return '';
    const pts = snapshot.lossHistory;
    const maxL = Math.max(1.5, ...pts);
    return pts
      .map((l, i) => {
        const x = pts.length === 1 ? 120 : (i / (pts.length - 1)) * 220 + 10;
        const y = 46 - (l / maxL) * 38;
        return `${x.toFixed(1)},${y.toFixed(1)}`;
      })
      .join(' ');
  }, [snapshot.lossHistory]);

  const decisionStyle = (decision: MathMlObservation['ml']['decision']) => {
    if (decision === 'TRUSTED') {
      return 'text-emerald-300 border-emerald-500/40 bg-emerald-950/40';
    }
    if (decision === 'REVIEW') {
      return 'text-amber-300 border-amber-500/40 bg-amber-950/40';
    }
    return 'text-rose-300 border-rose-500/40 bg-rose-950/40';
  };

  return (
    <div className="space-y-6">
      {/* Header & Interactive Probe Toolbar */}
      <div className="bg-slate-950 border border-slate-800 rounded-xl p-4 sm:p-5 space-y-4">
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-3 border-b border-slate-800 pb-4">
          <div className="space-y-1">
            <h2 className="text-base font-bold text-slate-100 flex items-center gap-2">
              <Cpu className="h-5 w-5 text-teal-400 shrink-0" />
              <span>Crypto + Set Theory + Geometry + Transparent ML Engine</span>
            </h2>
            <p className="text-xs text-slate-400 leading-relaxed">
              ሁሉም የUssdCast Bridge ትዕዛዞች በእውነተኛ ጊዜ በ4ቱ የሂሳብ ንብርብሮች ያልፋሉ — የML ሞዴሉም ያለ "Black-Box" በግልጽ ቀመር ሚዛኖቹን (w₁..w₅) እያስተካከለ ይማራል።
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2 shrink-0 text-xs font-mono tabular-nums text-slate-300">
            <span>Room: {roomId}</span>
            <span aria-hidden="true">·</span>
            <span>SGD Steps: {snapshot.steps}</span>
            <span aria-hidden="true">·</span>
            <span>
              Device:{' '}
              {deviceInfo?.deviceOwner
                ? 'Device Owner'
                : deviceInfo?.deviceAdmin
                ? 'Admin'
                : peerConnected
                ? 'Peer Online'
                : 'Awaiting Phone'}
            </span>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={() =>
              onProbeScenario({
                action: 'ussd',
                code: '*804#',
                label: 'Probe: Valid USSD *804#',
              })
            }
            className="min-h-[38px] px-3 rounded-lg bg-slate-900 hover:bg-slate-800 border border-slate-800 text-xs font-semibold text-teal-300 whitespace-nowrap"
          >
            Test Valid USSD (*804#)
          </button>
          <button
            type="button"
            onClick={() =>
              onProbeScenario({
                action: 'touch',
                touchX: Math.round(45 + Math.random() * 35),
                touchY: Math.round(52 + Math.random() * 28),
                label: 'Probe: Consent Tap Geometry',
              })
            }
            className="min-h-[38px] px-3 rounded-lg bg-slate-900 hover:bg-slate-800 border border-slate-800 text-xs font-semibold text-sky-300 whitespace-nowrap"
          >
            Test 2D Tap Geometry
          </button>
          <button
            type="button"
            onClick={() =>
              onProbeScenario({
                action: 'camera-policy',
                label: 'Probe: Role-Gated Camera Policy',
              })
            }
            className="min-h-[38px] px-3 rounded-lg bg-slate-900 hover:bg-slate-800 border border-slate-800 text-xs font-semibold text-amber-300 whitespace-nowrap"
          >
            Test Missing Role Set
          </button>
          <button
            type="button"
            onClick={() =>
              onProbeScenario({
                action: 'launch',
                label: 'Probe: Stale & Tampered Digest',
                tsOffsetMs: -360_000,
                tamperDigest: true,
              })
            }
            className="min-h-[38px] px-3 rounded-lg bg-slate-900 hover:bg-slate-800 border border-slate-800 text-xs font-semibold text-rose-300 whitespace-nowrap"
          >
            Test Tampered Digest + Replay
          </button>
          <button
            type="button"
            onClick={() =>
              onProbeScenario({
                action: 'silent-install',
                label: 'Probe: Forbidden Capability (ℬ)',
              })
            }
            className="min-h-[38px] px-3 rounded-lg bg-slate-900 hover:bg-slate-800 border border-slate-800 text-xs font-semibold text-rose-300 whitespace-nowrap"
          >
            Test Forbidden Set (ℬ)
          </button>
          <button
            type="button"
            onClick={onResetModel}
            className="min-h-[38px] px-3 rounded-lg bg-slate-900 hover:bg-slate-800 border border-slate-800 text-xs font-semibold text-slate-300 flex items-center gap-1.5 whitespace-nowrap ml-auto"
          >
            <RotateCcw className="h-3.5 w-3.5" />
            <span>Reset ML Weights</span>
          </button>
        </div>
      </div>

      {!selectedObs ? (
        <div className="bg-slate-950 border border-slate-800 rounded-xl p-8 text-center space-y-3">
          <p className="text-sm font-semibold text-slate-200">
            ገና የተመዘገበ ትዕዛዝ የለም (No observations recorded yet)
          </p>
          <p className="text-xs text-slate-400 max-w-lg mx-auto">
            ከላይ ካሉት የሙከራ ቁልፎች አንዱን ይንኩ ወይም ከ Live Controller ትዕዛዝ ሲልኩ የCrypto፣ Set Theory፣ Geometry እና ML ውጤቱ እዚህ ይታያል።
          </p>
        </div>
      ) : (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
          {/* Left 7 cols: Deep Explanation + Transparent ML Internals */}
          <div className="lg:col-span-7 space-y-6">
            {/* Deep Explanation Box */}
            <div className="bg-slate-950 border border-slate-800 rounded-xl p-4 sm:p-5 space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-800 pb-3">
                <div className="min-w-0">
                  <div className="text-xs text-slate-400 font-mono tabular-nums">
                    {new Date(selectedObs.ts).toLocaleTimeString()} · {selectedObs.direction.toUpperCase()} · {selectedObs.action}
                  </div>
                  <h3 className="text-sm font-bold text-slate-100 truncate">
                    {selectedObs.label}
                  </h3>
                </div>
                <div
                  className={`px-3 py-1.5 rounded-lg border text-xs font-mono font-bold tabular-nums flex items-center gap-1.5 ${decisionStyle(
                    selectedObs.ml.decision
                  )}`}
                >
                  {selectedObs.ml.decision === 'TRUSTED' ? (
                    <ShieldCheck className="h-4 w-4 shrink-0" />
                  ) : (
                    <ShieldAlert className="h-4 w-4 shrink-0" />
                  )}
                  <span>
                    {selectedObs.ml.decision} ({(selectedObs.ml.probability * 100).toFixed(1)}%)
                  </span>
                </div>
              </div>

              <div className="space-y-2 text-xs text-slate-200 leading-relaxed whitespace-pre-line">
                {selectedObs.ml.explanationAm}
              </div>

              <div className="pt-2 border-t border-slate-800 text-xs text-slate-400 leading-relaxed">
                {selectedObs.ml.epistemicLimitAm}
              </div>

              <div className="pt-2 border-t border-slate-800 flex flex-wrap items-center justify-between gap-2">
                <span className="text-xs text-slate-300">
                  ይህ ምልከታ ትክክለኛ ነው ወይስ አጠራጣሪ? (Supervised Gradient Teaching):
                </span>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => onTrainObservation(selectedObs.id, 1)}
                    className={`min-h-[38px] px-3.5 rounded-lg text-xs font-semibold transition-colors ${
                      selectedObs.userTrainedLabel === 1
                        ? 'bg-emerald-600 text-white'
                        : 'bg-slate-900 hover:bg-emerald-700 text-emerald-300 border border-slate-800'
                    }`}
                  >
                    Train: Normal (y = 1)
                  </button>
                  <button
                    type="button"
                    onClick={() => onTrainObservation(selectedObs.id, 0)}
                    className={`min-h-[38px] px-3.5 rounded-lg text-xs font-semibold transition-colors ${
                      selectedObs.userTrainedLabel === 0
                        ? 'bg-rose-600 text-white'
                        : 'bg-slate-900 hover:bg-rose-700 text-rose-300 border border-slate-800'
                    }`}
                  >
                    Train: Anomaly (y = 0)
                  </button>
                </div>
              </div>
            </div>

            {/* Transparent ML Mathematical Internals */}
            <div className="bg-slate-950 border border-slate-800 rounded-xl p-4 sm:p-5 space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-800 pb-3">
                <h3 className="text-sm font-bold text-slate-100">
                  Transparent Machine Learning (Online Logistic SGD + Welford Z-Score)
                </h3>
                <span className="text-xs font-mono tabular-nums text-teal-300">
                  η = {snapshot.learningRate} · b = {snapshot.bias.toFixed(3)} · z = {selectedObs.ml.logit.toFixed(3)}
                </span>
              </div>

              <div className="overflow-x-auto">
                <table className="w-full text-left border-collapse text-xs">
                  <thead>
                    <tr className="border-b border-slate-800 text-slate-400">
                      <th className="py-2 pr-3 font-semibold">Feature (xᵢ)</th>
                      <th className="py-2 px-2 text-right font-semibold font-mono">Value xᵢ</th>
                      <th className="py-2 px-2 text-right font-semibold font-mono">Weight wᵢ</th>
                      <th className="py-2 px-2 text-right font-semibold font-mono">wᵢ·xᵢ</th>
                      <th className="py-2 pl-2 text-right font-semibold font-mono">Z-Score</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-800/70">
                    {selectedObs.ml.attributions.map((attr, idx) => (
                      <tr key={attr.name} className="hover:bg-slate-900/50">
                        <td className="py-2.5 pr-3">
                          <div className="font-medium text-slate-200">{attr.name}</div>
                          <div className="text-[11px] text-slate-400">{attr.labelAm}</div>
                        </td>
                        <td className="py-2.5 px-2 text-right font-mono tabular-nums text-slate-200">
                          {attr.value.toFixed(3)}
                        </td>
                        <td className="py-2.5 px-2 text-right font-mono tabular-nums text-teal-300">
                          {attr.weight.toFixed(3)}
                          {snapshot.lastWeightDelta && (
                            <span className="block text-[10px] text-slate-400">
                              Δ {snapshot.lastWeightDelta[idx] >= 0 ? '+' : ''}
                              {snapshot.lastWeightDelta[idx].toFixed(3)}
                            </span>
                          )}
                        </td>
                        <td className="py-2.5 px-2 text-right font-mono tabular-nums text-emerald-300">
                          {attr.contribution >= 0 ? '+' : ''}
                          {attr.contribution.toFixed(3)}
                        </td>
                        <td
                          className={`py-2.5 pl-2 text-right font-mono tabular-nums ${
                            Math.abs(attr.zScore) > 2 ? 'text-amber-300' : 'text-slate-300'
                          }`}
                        >
                          {attr.zScore >= 0 ? '+' : ''}
                          {attr.zScore.toFixed(2)}σ
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 pt-2 border-t border-slate-800 items-center">
                <div className="space-y-1 text-xs font-mono tabular-nums text-slate-300">
                  <div>
                    Welford Distance D_z:{' '}
                    <span className="text-amber-300">
                      {selectedObs.ml.welfordAnomalyDistance.toFixed(3)}
                    </span>
                  </div>
                  <div>
                    Last Cross-Entropy Loss ℒ:{' '}
                    <span className="text-teal-300">
                      {snapshot.lastLoss !== null ? snapshot.lastLoss.toFixed(4) : '— (Click Train)'}
                    </span>
                  </div>
                  <div>
                    Samples in Normal Centroid μ: {snapshot.sampleCount}
                  </div>
                </div>
                <div className="bg-slate-900 border border-slate-800 rounded-lg p-2.5">
                  <div className="text-[11px] text-slate-400 mb-1">
                    Binary Cross-Entropy Loss Curve ℒ(t)
                  </div>
                  {snapshot.lossHistory.length > 0 ? (
                    <svg viewBox="0 0 240 52" className="w-full h-12">
                      <polyline
                        fill="none"
                        stroke="#2dd4bf"
                        strokeWidth="2"
                        points={lossSparkline}
                      />
                    </svg>
                  ) : (
                    <div className="h-12 flex items-center text-[11px] text-slate-500">
                      "Train Normal" ወይም "Train Anomaly" ሲጫኑ Loss እዚህ ይሳላል
                    </div>
                  )}
                </div>
              </div>
            </div>
          </div>

          {/* Right 5 cols: Crypto + Set Theory + Geometry Visuals */}
          <div className="lg:col-span-5 space-y-6">
            {/* Layer 1: Crypto & Number Theory */}
            <div className="bg-slate-950 border border-slate-800 rounded-xl p-4 sm:p-5 space-y-2.5">
              <h3 className="text-sm font-bold text-slate-100 flex items-center gap-2">
                <Lock className="h-4 w-4 text-teal-400 shrink-0" />
                <span>1. Cryptography & Number Theory</span>
              </h3>
              <p className="text-xs text-slate-300 leading-relaxed">
                {selectedObs.crypto.summaryAm}
              </p>
              <div className="bg-slate-900 border border-slate-800 rounded-lg p-3 space-y-1.5 text-[11px] font-mono tabular-nums break-all">
                <div className="text-slate-400">
                  SHA-256 ({selectedObs.crypto.sha256Verified ? 'WebCrypto Verified' : 'Sync Ring'}):
                </div>
                <div className="text-teal-300">{selectedObs.crypto.sha256Hex}</div>
                <div className="text-slate-300 pt-1">
                  Residue mod (2³¹-1): {selectedObs.crypto.modularResidue} · gcd(r, p) ={' '}
                  {selectedObs.crypto.gcdWithPrime}
                </div>
                <div className="text-slate-300">
                  Replay Δt: {selectedObs.crypto.replayDeltaMs} ms · Digest Match:{' '}
                  {selectedObs.crypto.digestMatched ? 'TRUE' : 'MISMATCH'}
                </div>
                <div className="text-slate-400 pt-1">
                  APK Signing SHA-256: {APK_SIGNING_CHECKSUM.slice(0, 22)}... (256-bit / NISQ Quantum-Safe)
                </div>
              </div>
            </div>

            {/* Layer 2: Set Theory & Policy Lattice */}
            <div className="bg-slate-950 border border-slate-800 rounded-xl p-4 sm:p-5 space-y-2.5">
              <h3 className="text-sm font-bold text-slate-100 flex items-center gap-2">
                <Layers className="h-4 w-4 text-emerald-400 shrink-0" />
                <span>2. Set Theory & Kernel Policy Lattice</span>
              </h3>
              <p className="text-xs text-slate-300 leading-relaxed">
                {selectedObs.setTheory.summaryAm}
              </p>
              <div className="bg-slate-900 border border-slate-800 rounded-lg p-3 space-y-1.5 text-xs font-mono">
                <div className="text-emerald-300 break-all">
                  {selectedObs.setTheory.formalExpression}
                </div>
                <div className="text-[11px] text-slate-300">
                  Active Set R = {'{'}
                  {selectedObs.setTheory.activeRoles.join(', ')}
                  {'}'}
                </div>
                <div className="text-[11px] text-slate-400">
                  Required Role: {selectedObs.setTheory.requiredRole} · Disjoint (𝒜 ∩ ℬ = ∅):{' '}
                  {selectedObs.setTheory.disjointInvariantHolds ? 'HOLDS' : 'VIOLATION'}
                </div>
              </div>
            </div>

            {/* Layer 3: Geometry (2D Screen + 5D Vector Radar) */}
            <div className="bg-slate-950 border border-slate-800 rounded-xl p-4 sm:p-5 space-y-3">
              <h3 className="text-sm font-bold text-slate-100 flex items-center gap-2">
                <Compass className="h-4 w-4 text-sky-400 shrink-0" />
                <span>3. Geometry (2D Screen & 5D Vector Space)</span>
              </h3>
              <p className="text-xs text-slate-300 leading-relaxed">
                {selectedObs.geometry.summaryAm}
              </p>

              <div className="grid grid-cols-2 gap-3">
                {/* 2D Screen Space SVG */}
                <div className="bg-slate-900 border border-slate-800 rounded-lg p-2.5 flex flex-col items-center">
                  <div className="text-[11px] text-slate-400 mb-1.5 self-start">
                    2D Phone Space [0,100]²
                  </div>
                  <svg viewBox="0 0 120 180" className="w-full max-w-[130px] h-40 bg-slate-950 rounded border border-slate-800">
                    {/* Consent Dialog Zone */}
                    <rect
                      x="54"
                      y="99"
                      width="54"
                      height="54"
                      fill="rgba(16, 185, 129, 0.12)"
                      stroke="rgba(16, 185, 129, 0.45)"
                      strokeDasharray="3 2"
                    />
                    {/* Top-Right Menu Zone */}
                    <rect
                      x="90"
                      y="0"
                      width="30"
                      height="36"
                      fill="rgba(56, 189, 248, 0.12)"
                      stroke="rgba(56, 189, 248, 0.45)"
                    />
                    {/* Touch Trail */}
                    {touchTrail.map((pt, i) => (
                      <circle
                        key={`${pt.x}-${pt.y}-${i}`}
                        cx={(pt.x / 100) * 120}
                        cy={(pt.y / 100) * 180}
                        r="2.5"
                        fill="rgba(148, 163, 184, 0.55)"
                      />
                    ))}
                    {/* Learned 2D Centroid */}
                    <circle
                      cx={(selectedObs.geometry.centroid2D.x / 100) * 120}
                      cy={(selectedObs.geometry.centroid2D.y / 100) * 180}
                      r="4"
                      fill="none"
                      stroke="#fbbf24"
                      strokeWidth="1.5"
                    />
                    {/* Active 2D Point */}
                    {selectedObs.geometry.point2D && (
                      <circle
                        cx={(selectedObs.geometry.point2D.x / 100) * 120}
                        cy={(selectedObs.geometry.point2D.y / 100) * 180}
                        r="5"
                        fill="#ef4444"
                        stroke="#ffffff"
                        strokeWidth="1.2"
                      />
                    )}
                  </svg>
                  <div className="text-[10px] font-mono tabular-nums text-slate-400 mt-1.5">
                    Centroid: ({selectedObs.geometry.centroid2D.x}, {selectedObs.geometry.centroid2D.y})
                  </div>
                </div>

                {/* 5D Vector Radar SVG */}
                <div className="bg-slate-900 border border-slate-800 rounded-lg p-2.5 flex flex-col items-center">
                  <div className="text-[11px] text-slate-400 mb-1.5 self-start">
                    5D Vector vs Centroid μ
                  </div>
                  <svg viewBox="0 0 220 220" className="w-full max-w-[160px] h-40">
                    <circle cx="110" cy="110" r="76" fill="none" stroke="#1e293b" strokeWidth="1" />
                    <circle cx="110" cy="110" r="48" fill="none" stroke="#1e293b" strokeWidth="1" />
                    <circle cx="110" cy="110" r="22" fill="none" stroke="#1e293b" strokeWidth="1" />
                    {radarPoints.axes.map((ax) => (
                      <g key={ax.name}>
                        <line
                          x1="110"
                          y1="110"
                          x2={ax.x2}
                          y2={ax.y2}
                          stroke="#334155"
                          strokeWidth="1"
                        />
                        <text
                          x={ax.lx}
                          y={ax.ly}
                          textAnchor="middle"
                          dominantBaseline="middle"
                          fill="#94a3b8"
                          fontSize="10"
                        >
                          {ax.name}
                        </text>
                      </g>
                    ))}
                    <polygon
                      points={radarPoints.meanPts}
                      fill="rgba(251, 191, 36, 0.14)"
                      stroke="#fbbf24"
                      strokeWidth="1.5"
                      strokeDasharray="3 2"
                    />
                    <polygon
                      points={radarPoints.xPts}
                      fill="rgba(45, 212, 191, 0.24)"
                      stroke="#2dd4bf"
                      strokeWidth="2"
                    />
                  </svg>
                  <div className="text-[10px] font-mono tabular-nums text-slate-400 mt-1.5">
                    cos(θ) = {selectedObs.geometry.cosineSimilarity.toFixed(3)} · ‖x-μ‖ ={' '}
                    {selectedObs.geometry.centroidDistance5D.toFixed(3)}
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* Observation Ledger Table */}
      <div className="bg-slate-950 border border-slate-800 rounded-xl p-4 sm:p-5 space-y-3">
        <div className="flex items-center justify-between gap-2">
          <h3 className="text-sm font-bold text-slate-100 flex items-center gap-2">
            <Binary className="h-4 w-4 text-teal-400 shrink-0" />
            <span>Live Observation Ledger ({observations.length})</span>
          </h3>
          <span className="text-xs text-slate-400">
            ረድፍ ይንኩ እና እያንዳንዱን ክስተት በዝርዝር ይመርምሩ
          </span>
        </div>

        <div className="overflow-x-auto">
          <table className="w-full text-left border-collapse text-xs">
            <thead>
              <tr className="border-b border-slate-800 text-slate-400">
                <th className="py-2 pr-3 font-semibold">Time</th>
                <th className="py-2 px-2 font-semibold">Source / Action</th>
                <th className="py-2 px-2 font-semibold font-mono">SHA-256 Prefix</th>
                <th className="py-2 px-2 text-right font-semibold font-mono">5D Dist</th>
                <th className="py-2 px-2 text-right font-semibold font-mono">ML σ(z)</th>
                <th className="py-2 pl-2 text-right font-semibold">Verdict</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-800/70">
              {observations.map((obs) => {
                const isSelected = selectedObs?.id === obs.id;
                return (
                  <tr
                    key={obs.id}
                    onClick={() => setSelectedId(obs.id)}
                    className={`cursor-pointer transition-colors ${
                      isSelected ? 'bg-slate-900' : 'hover:bg-slate-900/50'
                    }`}
                  >
                    <td className="py-2.5 pr-3 font-mono tabular-nums text-slate-400 whitespace-nowrap">
                      {new Date(obs.ts).toLocaleTimeString([], {
                        hour: '2-digit',
                        minute: '2-digit',
                        second: '2-digit',
                      })}
                    </td>
                    <td className="py-2.5 px-2 text-slate-200">
                      <span className="font-mono text-teal-300">{obs.action}</span>
                      <span className="text-slate-400"> · {obs.label}</span>
                    </td>
                    <td className="py-2.5 px-2 font-mono tabular-nums text-slate-400">
                      {obs.crypto.sha256Hex.slice(0, 14)}…
                    </td>
                    <td className="py-2.5 px-2 text-right font-mono tabular-nums text-slate-300">
                      {obs.geometry.centroidDistance5D.toFixed(3)}
                    </td>
                    <td className="py-2.5 px-2 text-right font-mono tabular-nums text-slate-200">
                      {(obs.ml.probability * 100).toFixed(1)}%
                    </td>
                    <td className="py-2.5 pl-2 text-right font-mono font-semibold whitespace-nowrap">
                      <span
                        className={
                          obs.ml.decision === 'TRUSTED'
                            ? 'text-emerald-300'
                            : obs.ml.decision === 'REVIEW'
                            ? 'text-amber-300'
                            : 'text-rose-300'
                        }
                      >
                        {obs.ml.decision}
                      </span>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
};
