import { useEffect, useRef, useState } from 'react';
import { AvatarMood } from '../data/novaContent';

interface NovaCharacterInteractiveProps {
  mood: AvatarMood;
  size?: number;
  lookTarget?: { x: number; y: number } | null;
  onTriggerTap?: () => void;
  interactive?: boolean;
  className?: string;
}

interface Particle {
  x: number;
  y: number;
  vx: number;
  vy: number;
  r: number;
  alpha: number;
}

export function NovaCharacterInteractive({
  mood,
  size = 240,
  lookTarget = null,
  onTriggerTap,
  interactive = true,
  className = '',
}: NovaCharacterInteractiveProps) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const moodRef = useRef<AvatarMood>(mood);
  const targetRef = useRef<{ x: number; y: number } | null>(lookTarget);
  const jumpImpulseRef = useRef<{ start: number; strength: number } | null>(null);
  const [tapCount, setTapCount] = useState(0);

  useEffect(() => {
    moodRef.current = mood;
  }, [mood]);

  useEffect(() => {
    targetRef.current = lookTarget;
  }, [lookTarget]);

  const handleTap = () => {
    jumpImpulseRef.current = { start: performance.now(), strength: 1 };
    setTapCount((c) => c + 1);
    onTriggerTap?.();
  };

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const prefersReduced =
      typeof window !== 'undefined' &&
      window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;

    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    canvas.width = size * dpr;
    canvas.height = size * dpr;

    const particles: Particle[] = Array.from({ length: 24 }, (_, idx) => ({
      x: ((idx * 47) % size) / size,
      y: ((idx * 73) % size) / size,
      vx: (((idx % 5) - 2) * 0.00025) || 0.00018,
      vy: -0.00035 - (idx % 4) * 0.00012,
      r: 1 + (idx % 3) * 0.7,
      alpha: 0.14 + (idx % 4) * 0.08,
    }));

    let yaw = 0;
    let pitch = 0;
    let jump = 0;
    let squash = 0;
    let zoom = 1;
    let happy = 0;
    let blink = 0;
    let nextBlinkAt = performance.now() + 2400;
    let doubleBlinkQueued = false;
    let frameId = 0;

    const lerp = (a: number, b: number, t: number) => a + (b - a) * t;

    const render = (now: number) => {
      const m = moodRef.current;
      const tSec = now * 0.001;

      // Ambient particle drift
      ctx.save();
      ctx.scale(dpr, dpr);
      ctx.clearRect(0, 0, size, size);

      if (!prefersReduced) {
        for (const p of particles) {
          p.x += p.vx;
          p.y += p.vy;
          if (p.y < -0.05) p.y = 1.05;
          if (p.x < -0.05) p.x = 1.05;
          if (p.x > 1.05) p.x = -0.05;
          ctx.beginPath();
          ctx.arc(p.x * size, p.y * size, p.r, 0, Math.PI * 2);
          ctx.fillStyle = `rgba(36, 232, 166, ${p.alpha})`;
          ctx.fill();
        }
      }

      // Compute desired look & gesture state
      let desiredYaw = 0;
      let desiredPitch = 0;
      let desiredJump = 0;
      let desiredSquash = 0;
      let desiredZoom = 1;
      let desiredHappy = 0;

      const extLook = targetRef.current;
      if (extLook) {
        desiredYaw = Math.max(-0.85, Math.min(0.85, extLook.x));
        desiredPitch = Math.max(-0.7, Math.min(0.7, extLook.y));
        desiredZoom = 1.06;
      } else if (m === 'THINKING') {
        desiredPitch = -0.42;
        desiredYaw = prefersReduced ? 0 : Math.sin(tSec * 2.1) * 0.56;
        desiredJump = 0.14;
      } else if (m === 'LISTENING') {
        desiredPitch = -0.1;
        desiredZoom = 1.1;
      } else if (m === 'SPEAKING') {
        desiredYaw = prefersReduced ? 0 : Math.sin(tSec * 1.8) * 0.14;
        desiredPitch = -0.05;
        desiredHappy = !prefersReduced && (tSec % 4.2 > 3.6) ? 1 : 0;
      } else if (m === 'RECORDING') {
        desiredYaw = prefersReduced ? 0 : Math.sin(tSec * 1.4) * 0.45;
        desiredPitch = prefersReduced ? 0 : Math.cos(tSec * 1.1) * 0.25;
        desiredZoom = 1.05;
      } else if (m === 'OFFLINE') {
        desiredZoom = 0.94;
        desiredPitch = 0.16;
      } else if (!prefersReduced) {
        // Playful idle micro-choreography
        const cycle = tSec % 7.5;
        if (cycle > 5.8 && cycle < 6.4) {
          desiredJump = Math.sin(((cycle - 5.8) / 0.6) * Math.PI) * 0.72;
          desiredSquash = -0.14;
          desiredHappy = 1;
        } else if (cycle >= 6.4 && cycle < 6.65) {
          desiredSquash = 0.2;
          desiredHappy = 1;
        } else if (cycle > 2.2 && cycle < 3.6) {
          desiredYaw = Math.sin(((cycle - 2.2) / 1.4) * Math.PI) * 0.48;
          desiredPitch = -0.15;
        }
      }

      // Click jump impulse
      const imp = jumpImpulseRef.current;
      if (imp) {
        const elapsed = (now - imp.start) / 1000;
        if (elapsed < 0.75) {
          if (elapsed < 0.1) {
            desiredSquash = 0.22;
          } else if (elapsed < 0.38) {
            const p = (elapsed - 0.1) / 0.28;
            desiredJump = Math.max(desiredJump, Math.sin(p * Math.PI) * 0.92);
            desiredSquash = -0.16;
            desiredHappy = 1;
            desiredZoom = 1.14;
          } else if (elapsed < 0.54) {
            desiredSquash = 0.22;
            desiredHappy = 1;
          } else {
            desiredHappy = 0.6;
          }
        } else {
          jumpImpulseRef.current = null;
        }
      }

      // Natural blinking
      if (!prefersReduced) {
        if (now >= nextBlinkAt) {
          blink = 1;
          if (now >= nextBlinkAt + 115) {
            blink = 0;
            if (!doubleBlinkQueued && Math.random() < 0.28) {
              doubleBlinkQueued = true;
              nextBlinkAt = now + 110;
            } else {
              doubleBlinkQueued = false;
              nextBlinkAt = now + 2200 + Math.random() * 2100;
            }
          }
        } else {
          blink = lerp(blink, 0, 0.3);
        }
      }

      const smoothFactor = prefersReduced ? 1 : 0.14;
      yaw = lerp(yaw, desiredYaw, smoothFactor);
      pitch = lerp(pitch, desiredPitch, smoothFactor);
      jump = lerp(jump, desiredJump, 0.22);
      squash = lerp(squash, desiredSquash, 0.22);
      zoom = lerp(zoom, desiredZoom, smoothFactor);
      happy = lerp(happy, desiredHappy, 0.25);

      const baseRadius = size * 0.285;
      const groundY = size * 0.84;
      const breath = prefersReduced ? 0 : Math.sin(tSec * 2.0) * 0.022;
      const speakingBounce =
        m === 'SPEAKING' && !prefersReduced ? Math.abs(Math.sin(tSec * 12.5)) * 0.095 : 0;
      const listeningPulse =
        m === 'LISTENING' && !prefersReduced ? (0.5 + 0.5 * Math.sin(tSec * 6.5)) * 0.07 : 0;

      const totalJump = Math.max(0, jump + speakingBounce);
      const radius = baseRadius * Math.max(0.84, Math.min(1.24, zoom + breath + listeningPulse));

      const s = Math.max(-0.22, Math.min(0.25, squash));
      const scaleX = 1 + s;
      const scaleY = 1 - s * 0.82;

      const restCenterY = groundY - radius * scaleY - baseRadius * 0.09;
      const jumpLiftPx = totalJump * baseRadius * 0.56;
      const cx = size * 0.5 + yaw * baseRadius * 0.06;
      const cy = Math.max(radius * scaleY + size * 0.04, restCenterY - jumpLiftPx);

      const topLeftColor =
        m === 'THINKING' ? '#17C8FA' : m === 'OFFLINE' ? '#47889D' : '#09D1F9';
      const midColor = m === 'OFFLINE' ? '#3E9591' : '#15DFD2';
      const bottomRightColor =
        m === 'LISTENING' ? '#34F5A5' : m === 'OFFLINE' ? '#3E9D85' : '#2CEE9D';
      const glowRgba = m === 'OFFLINE' ? '62, 157, 133' : '36, 232, 166';

      // 1. Soft mint-cyan ground shadow / underglow
      const shadowLift = Math.max(0.42, Math.min(1, 1 - totalJump * 0.42));
      const shadowW = radius * (1.1 + s * 0.6) * shadowLift;
      const shadowH = radius * 0.25 * shadowLift;
      ctx.save();
      ctx.translate(size * 0.5 + yaw * baseRadius * 0.04, groundY);
      ctx.scale(1, Math.max(0.16, shadowH / shadowW));
      const shadowGrad = ctx.createRadialGradient(0, 0, 0, 0, 0, shadowW);
      shadowGrad.addColorStop(0, `rgba(${glowRgba}, ${0.56 * shadowLift})`);
      shadowGrad.addColorStop(0.55, `rgba(${glowRgba}, ${0.18 * shadowLift})`);
      shadowGrad.addColorStop(1, 'rgba(36, 232, 166, 0)');
      ctx.fillStyle = shadowGrad;
      ctx.beginPath();
      ctx.arc(0, 0, shadowW, 0, Math.PI * 2);
      ctx.fill();
      ctx.restore();

      // 2. Ambient orb aura
      const auraScale = m === 'LISTENING' ? 1.56 : m === 'SPEAKING' ? 1.48 : 1.38;
      const auraGrad = ctx.createRadialGradient(cx, cy, radius * 0.2, cx, cy, radius * auraScale);
      auraGrad.addColorStop(0, `rgba(${glowRgba}, ${m === 'OFFLINE' ? 0.14 : 0.28})`);
      auraGrad.addColorStop(1, 'rgba(36, 232, 166, 0)');
      ctx.fillStyle = auraGrad;
      ctx.beginPath();
      ctx.arc(cx, cy, radius * auraScale, 0, Math.PI * 2);
      ctx.fill();

      // Listening or Demo Recording indicator perimeter ring
      if (m === 'LISTENING') {
        const ringPulse = prefersReduced ? 0.5 : 0.5 + 0.5 * Math.sin(tSec * 7.0);
        ctx.strokeStyle = `rgba(52, 245, 165, ${0.4 + ringPulse * 0.35})`;
        ctx.lineWidth = Math.max(2, baseRadius * 0.055);
        ctx.beginPath();
        ctx.arc(cx, cy, radius * (1.17 + ringPulse * 0.09), 0, Math.PI * 2);
        ctx.stroke();
      } else if (m === 'RECORDING') {
        const recPulse = prefersReduced ? 0.5 : 0.5 + 0.5 * Math.sin(tSec * 4.5);
        ctx.strokeStyle = `rgba(248, 113, 113, ${0.42 + recPulse * 0.42})`;
        ctx.lineWidth = Math.max(2, baseRadius * 0.06);
        ctx.beginPath();
        ctx.arc(cx, cy, radius * (1.15 + recPulse * 0.06), 0, Math.PI * 2);
        ctx.stroke();
      }

      // 3. Body sphere + eyes inside unified squash-stretch & tilt
      const tiltDeg = yaw * 5.8;
      ctx.save();
      ctx.translate(cx, cy);
      ctx.rotate((tiltDeg * Math.PI) / 180);
      ctx.scale(scaleX, scaleY);

      const sphereGrad = ctx.createLinearGradient(
        -radius * 0.72,
        -radius * 0.78,
        radius * 0.78,
        radius * 0.78
      );
      sphereGrad.addColorStop(0, topLeftColor);
      sphereGrad.addColorStop(0.5, midColor);
      sphereGrad.addColorStop(1, bottomRightColor);
      ctx.fillStyle = sphereGrad;
      ctx.beginPath();
      ctx.arc(0, 0, radius, 0, Math.PI * 2);
      ctx.fill();

      // Specular bloom
      const specGrad = ctx.createRadialGradient(
        -radius * 0.28,
        -radius * 0.34,
        0,
        -radius * 0.28,
        -radius * 0.34,
        radius * 0.78
      );
      specGrad.addColorStop(0, m === 'OFFLINE' ? 'rgba(255,255,255,0.09)' : 'rgba(255,255,255,0.22)');
      specGrad.addColorStop(1, 'rgba(255,255,255,0)');
      ctx.fillStyle = specGrad;
      ctx.beginPath();
      ctx.arc(0, 0, radius, 0, Math.PI * 2);
      ctx.fill();

      // Subtle rim depth
      const rimGrad = ctx.createRadialGradient(
        -radius * 0.15,
        -radius * 0.18,
        radius * 0.55,
        -radius * 0.15,
        -radius * 0.18,
        radius * 1.06
      );
      rimGrad.addColorStop(0, 'rgba(6,95,70,0)');
      rimGrad.addColorStop(1, 'rgba(6,95,70,0.16)');
      ctx.fillStyle = rimGrad;
      ctx.beginPath();
      ctx.arc(0, 0, radius, 0, Math.PI * 2);
      ctx.fill();

      // 4. 2.5D projected eyes
      const maxYawRad = 0.8;
      const maxPitchRad = 0.62;
      const eyeSepRad = 0.3;
      const baseEyeW = radius * 0.145;
      const baseEyeH =
        m === 'LISTENING'
          ? radius * 0.295
          : m === 'OFFLINE'
            ? radius * 0.095
            : radius * 0.265;
      const useHappyChevrons = happy > 0.35 && m !== 'OFFLINE';

      ctx.fillStyle = m === 'OFFLINE' ? 'rgba(255,255,255,0.82)' : 'rgba(255,255,255,0.98)';
      ctx.strokeStyle = m === 'OFFLINE' ? 'rgba(255,255,255,0.82)' : 'rgba(255,255,255,0.98)';

      [-1, 1].forEach((side) => {
        const theta = yaw * maxYawRad + side * eyeSepRad;
        const foreshorten = Math.max(0.28, Math.min(1, Math.cos(theta)));
        const ex = radius * 0.9 * Math.sin(theta);
        const curveLift = (1 - Math.cos(theta)) * radius * 0.07;
        const ey = radius * (Math.sin(pitch * maxPitchRad) * 0.76 - 0.03) - curveLift;

        if (useHappyChevrons) {
          const chevronScale = (0.55 + happy * 0.45) * radius * 0.125;
          const cw = chevronScale * foreshorten;
          const ch = chevronScale * 0.72;
          ctx.lineWidth = radius * 0.088;
          ctx.lineCap = 'round';
          ctx.lineJoin = 'round';
          ctx.beginPath();
          if (side < 0) {
            ctx.moveTo(ex - cw * 0.75, ey - ch);
            ctx.lineTo(ex + cw * 0.65, ey);
            ctx.lineTo(ex - cw * 0.75, ey + ch);
          } else {
            ctx.moveTo(ex + cw * 0.75, ey - ch);
            ctx.lineTo(ex - cw * 0.65, ey);
            ctx.lineTo(ex + cw * 0.75, ey + ch);
          }
          ctx.stroke();
        } else {
          const ew = Math.max(radius * 0.055, baseEyeW * foreshorten);
          const eh = Math.max(radius * 0.042, baseEyeH * (1 - blink * 0.88));
          const r = ew * 0.5;
          ctx.beginPath();
          ctx.roundRect(ex - ew / 2, ey - eh / 2, ew, eh, r);
          ctx.fill();
        }
      });

      ctx.restore();
      ctx.restore();

      if (!prefersReduced) {
        frameId = requestAnimationFrame(render);
      }
    };

    frameId = requestAnimationFrame(render);
    return () => cancelAnimationFrame(frameId);
  }, [size]);

  return (
    <div
      className={`relative inline-flex items-center justify-center select-none ${className}`}
      style={{ width: size, height: size }}
    >
      {/* Subtle rotating orbital geometry rings */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-3 rounded-full border border-[#09D1F9]/20 nova-orbit-cw"
      >
        <span className="absolute -top-1 left-1/2 h-2 w-2 -translate-x-1/2 rounded-full bg-[#09D1F9]/80" />
      </div>
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-8 rounded-full border border-dashed border-[#2CEE9D]/18 nova-orbit-ccw"
      />

      {interactive ? (
        <button
          type="button"
          onClick={handleTap}
          data-testid="nova-interactive-orb"
          data-tap-count={tapCount}
          aria-label="Interact with Nova character — triggers jump and happy expression"
          className="relative cursor-pointer rounded-full focus:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] focus-visible:ring-offset-4 focus-visible:ring-offset-[#06090F]"
        >
          <canvas
            ref={canvasRef}
            style={{ width: size, height: size }}
            className="block"
          />
        </button>
      ) : (
        <canvas
          ref={canvasRef}
          style={{ width: size, height: size }}
          className="block"
        />
      )}
    </div>
  );
}
