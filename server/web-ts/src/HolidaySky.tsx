import { useEffect, useMemo, useRef, useState } from "react";

/**
 * Suasana Natal & Tahun Baru: kembang api + salju + lampu gantung.
 *
 * Implementasi mengikuti pola canvas particle yang ringan dari referensi
 * internet (satu canvas, bukan ratusan node DOM):
 * - Pool partikel tetap (typed array), nol alokasi per frame, jumlah dibatasi
 *   dan diskalakan ke lebar layar / hardwareConcurrency / Save-Data.
 * - devicePixelRatio dibatasi 1.5 supaya fill-rate HP kelas menengah aman.
 * - Fisika berbasis delta-time (sama di 60/90/120Hz), dt di-clamp.
 * - Loop berhenti saat tab hidden (Page Visibility API) dan tidak jalan sama
 *   sekali saat prefers-reduced-motion; ada tombol jeda (WCAG 2.2.2).
 * - pointer-events: none, tidak pernah menghalangi klik/scroll.
 * - Hanya aktif musim liburan (18 Des – 6 Jan); di luar itu komponen tidak
 *   me-render apa pun. `?holiday=1` memaksa nyala, `?holiday=0` mematikan.
 */

const COLORS = ["#FEE951", "#FF5A5F", "#3DD68C", "#4CC9F0", "#B388FF", "#FFF3D6"];
const BULB_COLORS = ["#FF5A5F", "#FEE951", "#3DD68C", "#4CC9F0"];

function seasonalActive(): boolean {
  if (typeof window === "undefined") return false;
  const forced = new URLSearchParams(window.location.search).get("holiday");
  if (forced === "1") return true;
  if (forced === "0") return false;
  const now = new Date();
  const m = now.getMonth(); // 0=Jan, 11=Des
  const d = now.getDate();
  return (m === 11 && d >= 18) || (m === 0 && d <= 6);
}

function greeting(): string {
  const now = new Date();
  if (now.getMonth() === 0) return `Selamat Tahun Baru ${now.getFullYear()}`;
  if (now.getDate() >= 31) return `Selamat menyambut ${now.getFullYear() + 1}`;
  return `Selamat Natal & menyambut ${now.getFullYear() + 1}`;
}

/** Titik lampu sepanjang tiga lengkung kabel (deterministik, tanpa random). */
function useBulbs() {
  return useMemo(() => {
    const bulbs: { x: number; y: number; color: string; delay: number }[] = [];
    const spans: [number, number, number][] = [
      [0, 400, 46],
      [400, 800, 58],
      [800, 1200, 46],
    ];
    let i = 0;
    for (const [x0, x1, sag] of spans) {
      const n = 9;
      for (let k = 1; k < n; k++) {
        const t = k / n;
        const x = x0 + (x1 - x0) * t;
        // Kurva kuadratik dengan titik kontrol di tengah bawah.
        const y = 6 + sag * 2 * t * (1 - t) + 8;
        bulbs.push({
          x,
          y,
          color: BULB_COLORS[i % BULB_COLORS.length],
          delay: (i % 7) * 0.35,
        });
        i++;
      }
    }
    return bulbs;
  }, []);
}

export default function HolidaySky() {
  const [active] = useState(seasonalActive);
  const [paused, setPaused] = useState(false);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const pausedRef = useRef(false);
  pausedRef.current = paused;
  const bulbs = useBulbs();

  useEffect(() => {
    if (!active) return;
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext("2d", { alpha: true });
    if (!ctx) return;

    const reducedMq = window.matchMedia("(prefers-reduced-motion: reduce)");
    if (reducedMq.matches) return; // lampu + sapaan statis saja

    const saveData =
      (navigator as Navigator & { connection?: { saveData?: boolean } })
        .connection?.saveData === true;
    const weakCpu = (navigator.hardwareConcurrency || 8) <= 4;
    const smallScreen = window.innerWidth < 640;
    const scale = saveData || weakCpu ? 0.55 : smallScreen ? 0.75 : 1;

    const MAX_SPARKS = Math.round(640 * scale);
    const MAX_ROCKETS = 20;
    const SNOW = Math.round((smallScreen ? 70 : 120) * scale);

    // Pool tetap: [x, y, vx, vy, life, maxLife, size, colorIdx]
    const sparks = new Float32Array(MAX_SPARKS * 8);
    let sparkCount = 0;
    // Roket: [x, y, vx, vy, targetY, colorIdx]
    const rockets = new Float32Array(MAX_ROCKETS * 6);
    let rocketCount = 0;
    // Salju: [x, y, r, speed, phase, sway]
    const snow = new Float32Array(SNOW * 6);

    let w = 0;
    let h = 0;
    let raf = 0;
    let last = performance.now();
    let nextLaunch = last + 350;
    let running = true;

    const resize = () => {
      const dpr = Math.min(1.5, window.devicePixelRatio || 1);
      w = window.innerWidth;
      h = window.innerHeight;
      canvas.width = Math.round(w * dpr);
      canvas.height = Math.round(h * dpr);
      canvas.style.width = `${w}px`;
      canvas.style.height = `${h}px`;
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    };
    resize();

    for (let i = 0; i < SNOW; i++) {
      const o = i * 6;
      snow[o] = Math.random() * w;
      snow[o + 1] = Math.random() * h;
      snow[o + 2] = 0.8 + Math.random() * 2.1;
      snow[o + 3] = 13 + Math.random() * 26; // px/detik
      snow[o + 4] = Math.random() * Math.PI * 2;
      snow[o + 5] = 8 + Math.random() * 20;
    }

    const launch = (fromX?: number) => {
      if (rocketCount >= MAX_ROCKETS) return;
      const o = rocketCount * 6;
      const x = fromX ?? w * (0.12 + Math.random() * 0.76);
      rockets[o] = x;
      rockets[o + 1] = h + 6;
      rockets[o + 2] = (Math.random() - 0.5) * 40;
      rockets[o + 3] = -(h * (0.85 + Math.random() * 0.35));
      rockets[o + 4] = h * (0.12 + Math.random() * 0.34);
      rockets[o + 5] = Math.floor(Math.random() * COLORS.length);
      rocketCount++;
    };

    const explode = (x: number, y: number, colorIdx: number) => {
      const n = Math.round((72 + Math.random() * 44) * scale);
      const ring = Math.random() < 0.3;
      const base = Math.random() * Math.PI * 2;
      for (let i = 0; i < n && sparkCount < MAX_SPARKS; i++) {
        const o = sparkCount * 8;
        const angle = ring
          ? base + (i / n) * Math.PI * 2
          : Math.random() * Math.PI * 2;
        const speed = ring
          ? 150 + Math.random() * 26
          : 36 + Math.pow(Math.random(), 0.6) * 210;
        sparks[o] = x;
        sparks[o + 1] = y;
        sparks[o + 2] = Math.cos(angle) * speed;
        sparks[o + 3] = Math.sin(angle) * speed;
        sparks[o + 4] = 0;
        sparks[o + 5] = 0.9 + Math.random() * 1.1;
        sparks[o + 6] = 1 + Math.random() * 1.5;
        sparks[o + 7] =
          Math.random() < 0.78
            ? colorIdx
            : Math.floor(Math.random() * COLORS.length);
        sparkCount++;
      }
    };

    const frame = (now: number) => {
      if (!running) return;
      raf = requestAnimationFrame(frame);
      const dt = Math.min(0.05, (now - last) / 1000);
      last = now;
      if (pausedRef.current || document.hidden) {
        ctx.clearRect(0, 0, w, h);
        return;
      }

      // Pudar jejak (canvas transparan): destination-out, diskalakan dt
      // supaya panjang trail sama di refresh rate berapa pun.
      ctx.globalCompositeOperation = "destination-out";
      ctx.fillStyle = `rgba(0,0,0,${Math.min(1, dt * 11)})`;
      ctx.fillRect(0, 0, w, h);
      ctx.globalCompositeOperation = "lighter";

      if (now >= nextLaunch) {
        launch();
        if (Math.random() < 0.35) launch();
        nextLaunch = now + 950 + Math.random() * 1100;
      }

      // Roket naik, meledak di targetY.
      for (let i = rocketCount - 1; i >= 0; i--) {
        const o = i * 6;
        rockets[o] += rockets[o + 2] * dt;
        rockets[o + 1] += rockets[o + 3] * dt;
        rockets[o + 3] += h * 0.55 * dt; // gravitasi roket
        ctx.globalAlpha = 0.9;
        ctx.fillStyle = "#FFF3D6";
        ctx.beginPath();
        ctx.arc(rockets[o], rockets[o + 1], 1.8, 0, Math.PI * 2);
        ctx.fill();
        if (rockets[o + 1] <= rockets[o + 4] || rockets[o + 3] >= -40) {
          explode(rockets[o], rockets[o + 1], rockets[o + 5]);
          rocketCount--;
          rockets.copyWithin(o, rocketCount * 6, rocketCount * 6 + 6);
        }
      }

      // Percikan: gravitasi + drag eksponensial + kedip di akhir umur.
      ctx.lineCap = "round";
      for (let i = sparkCount - 1; i >= 0; i--) {
        const o = i * 8;
        sparks[o + 4] += dt;
        if (sparks[o + 4] >= sparks[o + 5]) {
          sparkCount--;
          sparks.copyWithin(o, sparkCount * 8, sparkCount * 8 + 8);
          continue;
        }
        const drag = Math.exp(-1.35 * dt);
        sparks[o + 2] *= drag;
        sparks[o + 3] = sparks[o + 3] * drag + 118 * dt;
        const px = sparks[o];
        const py = sparks[o + 1];
        sparks[o] += sparks[o + 2] * dt;
        sparks[o + 1] += sparks[o + 3] * dt;
        const lifeRatio = 1 - sparks[o + 4] / sparks[o + 5];
        const twinkle =
          lifeRatio < 0.35 && Math.sin(now * 0.03 + i) > 0.35 ? 0.25 : 1;
        ctx.globalAlpha = Math.min(1, lifeRatio * 1.7) * twinkle;
        ctx.strokeStyle = COLORS[sparks[o + 7] | 0];
        ctx.lineWidth = sparks[o + 6];
        ctx.beginPath();
        ctx.moveTo(px, py);
        ctx.lineTo(sparks[o], sparks[o + 1]);
        ctx.stroke();
      }

      // Salju: jatuh pelan + goyang sinus, digambar sebagai lingkaran lembut.
      ctx.globalCompositeOperation = "source-over";
      ctx.fillStyle = "#FFFFFF";
      for (let i = 0; i < SNOW; i++) {
        const o = i * 6;
        snow[o + 1] += snow[o + 3] * dt;
        snow[o + 4] += dt * 0.7;
        if (snow[o + 1] > h + 4) {
          snow[o + 1] = -4;
          snow[o] = Math.random() * w;
        }
        const x = snow[o] + Math.sin(snow[o + 4]) * snow[o + 5] * 0.35;
        ctx.globalAlpha = 0.22 + (snow[o + 2] / 2.9) * 0.42;
        ctx.beginPath();
        ctx.arc(x, snow[o + 1], snow[o + 2], 0, Math.PI * 2);
        ctx.fill();
      }
      ctx.globalAlpha = 1;
    };
    raf = requestAnimationFrame(frame);

    // Ketuk area kosong = luncurkan kembang api dari titik itu.
    const onPointer = (e: PointerEvent) => {
      if (pausedRef.current) return;
      const t = e.target as Element | null;
      if (t?.closest?.("a, button, input, select, textarea, [role='button']"))
        return;
      launch(e.clientX);
    };
    window.addEventListener("pointerdown", onPointer, { passive: true });

    let resizeTimer = 0;
    const onResize = () => {
      window.clearTimeout(resizeTimer);
      resizeTimer = window.setTimeout(resize, 160);
    };
    window.addEventListener("resize", onResize);

    const onVisibility = () => {
      last = performance.now(); // hindari lompatan dt saat tab aktif lagi
    };
    document.addEventListener("visibilitychange", onVisibility);

    const onReducedChange = () => {
      if (reducedMq.matches) {
        running = false;
        cancelAnimationFrame(raf);
        ctx.clearRect(0, 0, w, h);
      }
    };
    reducedMq.addEventListener("change", onReducedChange);

    return () => {
      running = false;
      cancelAnimationFrame(raf);
      window.clearTimeout(resizeTimer);
      window.removeEventListener("pointerdown", onPointer);
      window.removeEventListener("resize", onResize);
      document.removeEventListener("visibilitychange", onVisibility);
      reducedMq.removeEventListener("change", onReducedChange);
    };
  }, [active]);

  if (!active) return null;

  return (
    <>
      <style>{`
        @keyframes holiday-twinkle {
          0%, 100% { opacity: 1; }
          50% { opacity: 0.35; }
        }
        .holiday-bulb {
          animation: holiday-twinkle 2.6s ease-in-out infinite;
        }
        .holiday-paused .holiday-bulb {
          animation-play-state: paused;
        }
        @media (prefers-reduced-motion: reduce) {
          .holiday-bulb { animation: none !important; }
        }
      `}</style>

      <canvas
        ref={canvasRef}
        aria-hidden="true"
        className="fixed inset-0 z-[5] pointer-events-none"
      />

      {/* Lampu gantung di bawah nav */}
      <div
        aria-hidden="true"
        className={`fixed inset-x-0 top-[64px] z-[6] pointer-events-none ${
          paused ? "holiday-paused" : ""
        }`}
      >
        <svg
          viewBox="0 0 1200 72"
          preserveAspectRatio="none"
          className="block w-full h-[54px] sm:h-[64px]"
        >
          <path
            d="M0,6 Q200,52 400,6 Q600,64 800,6 Q1000,52 1200,6"
            fill="none"
            stroke="rgba(120,120,110,0.45)"
            strokeWidth="1.4"
          />
          {bulbs.map((b, i) => (
            <g key={i}>
              <line
                x1={b.x}
                y1={b.y - 7}
                x2={b.x}
                y2={b.y - 1}
                stroke="rgba(120,120,110,0.6)"
                strokeWidth="1.4"
              />
              <circle
                cx={b.x}
                cy={b.y + 3}
                r="9"
                fill={b.color}
                opacity="0.22"
                className="holiday-bulb"
                style={{ animationDelay: `${b.delay}s` }}
              />
              <circle
                cx={b.x}
                cy={b.y + 3}
                r="3.6"
                fill={b.color}
                className="holiday-bulb"
                style={{ animationDelay: `${b.delay}s` }}
              />
            </g>
          ))}
        </svg>
      </div>

      {/* Jeda animasi perayaan (aksesibilitas) */}
      <button
        type="button"
        onClick={() => setPaused((p) => !p)}
        aria-pressed={paused}
        className="fixed left-4 bottom-4 z-40 inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-[12px] font-medium backdrop-blur-md transition-opacity hover:opacity-85 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#FEE951]"
        style={{
          backgroundColor: "rgba(20,21,18,0.55)",
          color: "#F2F2ED",
          border: "1px solid rgba(242,242,237,0.22)",
        }}
      >
        <span aria-hidden="true">{paused ? "▶" : "❚❚"}</span>
        {paused ? "Nyalakan perayaan" : "Jeda perayaan"}
      </button>
    </>
  );
}

/** Pil sapaan musim, ditaruh di alur hero (bukan fixed, tidak menimpa judul). */
export function HolidayGreeting() {
  const [active] = useState(seasonalActive);
  if (!active) return null;
  return (
    <div className="hero-stagger hs-1 mb-5 flex justify-center">
      <span
        className="inline-flex items-center gap-2 rounded-full px-3.5 py-1.5 text-[12.5px] font-medium backdrop-blur-md"
        style={{
          backgroundColor: "rgba(20,21,18,0.55)",
          color: "#F2F2ED",
          border: "1px solid rgba(254,233,81,0.35)",
        }}
      >
        <span aria-hidden="true" style={{ color: "#FEE951" }}>
          ✦
        </span>
        {greeting()}
        <span aria-hidden="true" style={{ color: "#FF5A5F" }}>
          ✦
        </span>
      </span>
    </div>
  );
}
