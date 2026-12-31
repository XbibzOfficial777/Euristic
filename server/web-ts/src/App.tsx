import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  AlertCircle,
  ArrowRight,
  ArrowUpRight,
  Check,
  ChevronDown,
  Copy,
  Download,
  Heart,
  Menu,
  Moon,
  Plus,
  ShieldCheck,
  Sun,
  X,
} from "lucide-react";

import EuristicLogo from "./EuristicLogo";
import HolidaySky, { HolidayGreeting } from "./HolidaySky";
import {
  ABI_ORDER,
  detectAbi,
  readWebglRenderer,
  type AbiDetection,
  type AbiHints,
  type AbiKey,
  type AbiSignals,
} from "./lib/abi";

interface ReleaseAsset {
  fileName: string;
  size: number;
  sha256: string;
  url: string;
}

interface ReleaseManifest {
  versionName: string;
  versionCode: number;
  publishedAt: string;
  assets: Partial<Record<AbiKey, ReleaseAsset>>;
}

interface FeatureTab {
  id: string;
  num: string;
  label: string;
  titleLead: string;
  titleFade: string;
  body: string;
  meta: string;
  image: string;
  alt: string;
}

interface FaqItem {
  q: string;
  a: string;
}

const IMG_BERANDA = "/web/beranda.webp";
const IMG_LIRIK = "/web/lirik.webp";
const IMG_CARI = "/web/cari.webp";

const PREVIEW_MANIFEST: ReleaseManifest = {
  versionName: "1.1.4",
  versionCode: 101042,
  publishedAt: "2026-12-20T00:00:00Z",
  assets: {
    "arm64-v8a": {
      fileName: "euristic-1.1.4-arm64-v8a.apk",
      size: 19922944,
      sha256: "Menunggu manifest resmi /euristic/latest.json",
      url: "https://euristic.xbibzsubdo.web.id/euristic/latest.json",
    },
    "armeabi-v7a": {
      fileName: "euristic-1.1.4-armeabi-v7a.apk",
      size: 18664652,
      sha256: "Menunggu manifest resmi /euristic/latest.json",
      url: "https://euristic.xbibzsubdo.web.id/euristic/latest.json",
    },
    x86_64: {
      fileName: "euristic-1.1.4-x86_64.apk",
      size: 21076377,
      sha256: "Menunggu manifest resmi /euristic/latest.json",
      url: "https://euristic.xbibzsubdo.web.id/euristic/latest.json",
    },
    x86: {
      fileName: "euristic-1.1.4-x86.apk",
      size: 20447232,
      sha256: "Menunggu manifest resmi /euristic/latest.json",
      url: "https://euristic.xbibzsubdo.web.id/euristic/latest.json",
    },
  },
};

const fmtMB = (bytes: number): string =>
  `${(bytes / 1048576).toFixed(1).replace(".", ",")} MB`;

const fmtClock = (progress: number): string => {
  const totalSec = Math.round(progress * 234);
  const m = Math.floor(totalSec / 60);
  const s = totalSec % 60;
  return `${m}:${String(s).padStart(2, "0")}`;
};

const FEATURE_TABS: FeatureTab[] = [
  {
    id: "lyrics",
    num: "01",
    label: "Lirik per kata",
    titleLead: "Menyala tepat di tiap kata,",
    titleFade: "dengan terjemahan.",
    body: "Begitu lagu diputar, lirik dicari sendiri. Kalau ada versi per kata, setiap kata menyala mengikuti suara penyanyi. Tidak ada? Turun ke per baris, lalu teks biasa.",
    meta: "Prioritas: per kata · per baris · teks biasa",
    image: IMG_LIRIK,
    alt: "Layar lirik Euristic",
  },
  {
    id: "glass",
    num: "02",
    label: "Kaca cair",
    titleLead: "Antarmuka membiaskan,",
    titleFade: "sampai 120 Hz.",
    body: "Bilah navigasi dan mini player memakai kaca buram sungguhan. Bereaksi pada tekanan jari, kembali halus dengan pegas, dan nyaris diam saat idle agar baterai awet.",
    meta: "Adaptif layar · 60 Hz hingga 120 Hz",
    image: IMG_BERANDA,
    alt: "Layar beranda Euristic",
  },
  {
    id: "search",
    num: "03",
    label: "Cari & impor",
    titleLead: "Lagu, podcast, atau tautan,",
    titleFade: "dalam satu kolom.",
    body: "Saran muncul selagi mengetik. Chip Lagu dan Podcast tidak dicampur. Tempel tautan playlist Spotify, Apple Music, atau YouTube Music untuk impor langsung.",
    meta: "Impor: Spotify · Apple Music · YouTube Music",
    image: IMG_CARI,
    alt: "Layar cari Euristic",
  },
];

const EXTRAS: { title: string; detail: string }[] = [
  { title: "Dengar Bersama", detail: "Buat sesi, bagikan kode, putar bareng tersinkron." },
  { title: "Titik Temu", detail: "Paduan selera dari lagu yang benar-benar kalian putar." },
  { title: "Poster lagu", detail: "Kartu lagu di atas foto atau video galeri untuk status." },
  { title: "Equalizer & AutoEq", detail: "Preset bawaan plus pintasan equalizer sistem Android." },
  { title: "Offline & FLAC", detail: "Berkas lokal dan unduhan menyatu di satu pustaka." },
  { title: "Kilas Balik", detail: "Statistik dengar per bulan, kuartal, dan tahun." },
  { title: "Cadangan .euristic", detail: "Terkompresi rapat; berkas JSON lama tetap terbaca." },
  { title: "Android Auto & 3 bahasa", detail: "Indonesia, Inggris, Mandarin. Video musik: Coming Soon." },
];

const FAQS: FaqItem[] = [
  {
    q: "Bagaimana cara memasangnya?",
    a: "Unduh APK sesuai arsitektur HP, buka berkasnya, lalu izinkan pemasangan dari browser atau pengelola berkas. Euristic tidak ada di Play Store.",
  },
  {
    q: "Apakah APK ini aman?",
    a: "Ditandatangani kunci rilis Euristic dengan hash SHA-256 terbuka. Aplikasi memeriksa tanda tangan dan hash yang sama sebelum memasang pembaruan.",
  },
  {
    q: "Bagaimana pembaruannya?",
    a: "Euristic mengecek versi terbaru ke server ini sendiri dan menawarkan unduhan langsung di dalam aplikasi.",
  },
  {
    q: "Kenapa ukuran APK-nya kecil?",
    a: "Rilis memakai R8, minify, dan pemisahan per arsitektur. Berkas arm64 hanya sekitar 19 MB.",
  },
  {
    q: "Perlu akun?",
    a: "Tidak wajib. Kamu bisa langsung mencari dan memutar lagu. Masuk hanya untuk sinkronisasi playlist pribadi.",
  },
];

const HERO_VIEWS = [
  { id: "beranda", label: "Beranda", img: IMG_BERANDA, alt: "Beranda Euristic" },
  { id: "lirik", label: "Lirik", img: IMG_LIRIK, alt: "Lirik Euristic" },
  { id: "cari", label: "Cari", img: IMG_CARI, alt: "Cari Euristic" },
] as const;

/* Interactive Liquid Glass Tab Bar — draggable loupe slider + tap + keyboard */
function LiquidGlassTabBar({
  items,
  activeIndex,
  onChange,
  variant = "auto",
  ariaLabel,
}: {
  items: readonly { id: string; label: string }[];
  activeIndex: number;
  onChange: (idx: number) => void;
  variant?: "auto" | "dark";
  ariaLabel: string;
}) {
  const trackRef = useRef<HTMLDivElement | null>(null);
  const [dragging, setDragging] = useState(false);
  const [dragPos, setDragPos] = useState<number>(activeIndex);
  const dragStartRef = useRef<{ x: number; moved: boolean } | null>(null);
  const count = items.length;

  useEffect(() => {
    if (!dragging) {
      setDragPos(activeIndex);
    }
  }, [activeIndex, dragging]);

  const computePosFromClientX = useCallback(
    (clientX: number) => {
      const el = trackRef.current;
      if (!el) return activeIndex;
      const rect = el.getBoundingClientRect();
      const innerWidth = rect.width - 8;
      if (innerWidth <= 0) return activeIndex;
      const relX = clientX - (rect.left + 4);
      const cellW = innerWidth / count;
      const pos = relX / cellW - 0.5;
      return Math.max(0, Math.min(count - 1, pos));
    },
    [activeIndex, count]
  );

  const handlePointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (e.button !== 0 && e.pointerType === "mouse") return;
    e.currentTarget.setPointerCapture(e.pointerId);
    const pos = computePosFromClientX(e.clientX);
    dragStartRef.current = { x: e.clientX, moved: false };
    setDragging(true);
    setDragPos(pos);
  };

  const handlePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!dragging || !dragStartRef.current) return;
    if (Math.abs(e.clientX - dragStartRef.current.x) > 4) {
      dragStartRef.current.moved = true;
    }
    const pos = computePosFromClientX(e.clientX);
    setDragPos(pos);
    const nearest = Math.round(pos);
    if (nearest !== activeIndex && dragStartRef.current.moved) {
      onChange(nearest);
    }
  };

  const finishDrag = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!dragging) return;
    const finalPos = computePosFromClientX(e.clientX);
    const nearest = Math.max(0, Math.min(count - 1, Math.round(finalPos)));
    setDragging(false);
    setDragPos(nearest);
    onChange(nearest);
    dragStartRef.current = null;
    try {
      e.currentTarget.releasePointerCapture(e.pointerId);
    } catch {
      // ignore if already released
    }
  };

  const handleKeyDown = (e: React.KeyboardEvent<HTMLDivElement>) => {
    if (e.key === "ArrowRight") {
      e.preventDefault();
      onChange((activeIndex + 1) % count);
    } else if (e.key === "ArrowLeft") {
      e.preventDefault();
      onChange((activeIndex - 1 + count) % count);
    }
  };

  const highlightedIdx = dragging ? Math.round(dragPos) : activeIndex;
  const pct = (dragPos / count) * 100;

  return (
    <div
      ref={trackRef}
      role="tablist"
      aria-label={ariaLabel}
      tabIndex={0}
      onKeyDown={handleKeyDown}
      onPointerDown={handlePointerDown}
      onPointerMove={handlePointerMove}
      onPointerUp={finishDrag}
      onPointerCancel={finishDrag}
      className={`lg-tab-track relative inline-grid select-none cursor-grab active:cursor-grabbing focus:outline-none focus-visible:ring-2 focus-visible:ring-[#FEE951] ${
        variant === "dark" ? "lg-tab-track--dark" : "lg-tab-track--auto"
      }`}
      style={{
        gridTemplateColumns: `repeat(${count}, minmax(0, 1fr))`,
        touchAction: "pan-y",
      }}
    >
      {/* Floating draggable Liquid Glass lens pill */}
      <div
        aria-hidden="true"
        className={`lg-tab-lens ${dragging ? "is-dragging" : ""} ${
          variant === "dark" ? "lg-tab-lens--dark" : "lg-tab-lens--auto"
        }`}
        style={{
          width: `calc((100% - 8px) / ${count})`,
          left: "4px",
          transform: `translate3d(${pct * count}%, 0, 0) scale(${
            dragging ? "1.06, 1.14" : "1, 1"
          })`,
        }}
      />
      {items.map((item, idx) => {
        const active = idx === highlightedIdx;
        return (
          <span
            key={item.id}
            role="tab"
            aria-selected={active}
            className={`lg-tab-item relative z-10 flex items-center justify-center whitespace-nowrap font-medium ${
              active ? "is-active" : ""
            }`}
          >
            {item.label}
          </span>
        );
      })}
    </div>
  );
}

/* Hand-drawn sketchbook outline doodles (adaptive stroke via CSS variables + #FEE951 fills) */
function DoodlePileLeft({ offset }: { offset: number }) {
  return (
    <svg
      viewBox="0 0 320 340"
      fill="none"
      aria-hidden="true"
      style={{ transform: `translate3d(0, ${offset * -0.18}px, 0)` }}
      className="doodle-pile w-[220px] sm:w-[290px] lg:w-[340px] h-auto select-none pointer-events-none"
    >
      {/* Cassette tape */}
      <g transform="translate(22, 168) rotate(-14)">
        <rect x="0" y="0" width="96" height="62" rx="8" fill="var(--doodle-fill)" stroke="var(--doodle-stroke)" strokeWidth="2.2" />
        <rect x="10" y="10" width="76" height="24" rx="4" fill="#FEE951" stroke="#1D1D1B" strokeWidth="1.8" />
        <circle cx="30" cy="22" r="6" fill="var(--doodle-fill)" stroke="#1D1D1B" strokeWidth="1.8" />
        <circle cx="66" cy="22" r="6" fill="var(--doodle-fill)" stroke="#1D1D1B" strokeWidth="1.8" />
        <path d="M18 62 L26 48 H70 L78 62" stroke="var(--doodle-stroke)" strokeWidth="2" />
        <circle cx="38" cy="55" r="2" fill="var(--doodle-stroke)" />
        <circle cx="58" cy="55" r="2" fill="var(--doodle-stroke)" />
      </g>
      {/* Headphones */}
      <g transform="translate(88, 66) rotate(12)">
        <path d="M18 52 C18 14, 86 14, 86 52" stroke="var(--doodle-stroke)" strokeWidth="2.4" strokeLinecap="round" />
        <rect x="8" y="46" width="18" height="32" rx="8" fill="#FEE951" stroke="#1D1D1B" strokeWidth="2.2" />
        <rect x="78" y="46" width="18" height="32" rx="8" fill="var(--doodle-fill)" stroke="var(--doodle-stroke)" strokeWidth="2.2" />
      </g>
      {/* Vinyl disc */}
      <g transform="translate(158, 212) rotate(-8)">
        <circle cx="48" cy="48" r="44" fill="var(--doodle-fill)" stroke="var(--doodle-stroke)" strokeWidth="2.2" />
        <circle cx="48" cy="48" r="32" stroke="var(--doodle-stroke)" strokeWidth="1.4" strokeDasharray="5 5" />
        <circle cx="48" cy="48" r="16" fill="#FEE951" stroke="#1D1D1B" strokeWidth="2" />
        <circle cx="48" cy="48" r="4" fill="#1D1D1B" />
      </g>
      {/* Beamed eighth notes */}
      <g transform="translate(36, 98) rotate(-20)">
        <ellipse cx="10" cy="42" rx="8" ry="6" fill="#FEE951" stroke="#1D1D1B" strokeWidth="2" />
        <ellipse cx="42" cy="34" rx="8" ry="6" fill="var(--doodle-fill)" stroke="var(--doodle-stroke)" strokeWidth="2" />
        <path d="M17 40 V10 L49 2 V32" stroke="var(--doodle-stroke)" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" />
        <path d="M17 18 L49 10" stroke="var(--doodle-stroke)" strokeWidth="2" />
      </g>
      {/* Spark star */}
      <path d="M214 96 L220 112 L236 118 L220 124 L214 140 L208 124 L192 118 L208 112 Z" fill="#FEE951" stroke="#1D1D1B" strokeWidth="2" strokeLinejoin="round" />
      {/* Mini speaker */}
      <g transform="translate(64, 248) rotate(8)">
        <rect x="0" y="0" width="54" height="72" rx="10" fill="var(--doodle-fill)" stroke="var(--doodle-stroke)" strokeWidth="2.2" />
        <circle cx="27" cy="22" r="9" fill="var(--sunken)" stroke="var(--doodle-stroke)" strokeWidth="1.9" />
        <circle cx="27" cy="48" r="15" fill="var(--doodle-fill)" stroke="var(--doodle-stroke)" strokeWidth="2" />
        <circle cx="27" cy="48" r="5" fill="#FEE951" stroke="#1D1D1B" strokeWidth="1.6" />
      </g>
      {/* Squiggle wave */}
      <path d="M14 38 C28 24, 42 52, 56 38 C70 24, 84 52, 98 38" stroke="var(--doodle-stroke)" strokeWidth="2" strokeLinecap="round" />
      {/* Guitar pick */}
      <g transform="translate(226, 152) rotate(24)">
        <path d="M20 0 C38 0, 44 22, 20 44 C-4 22, 2 0, 20 0 Z" fill="var(--doodle-fill)" stroke="var(--doodle-stroke)" strokeWidth="2" />
        <path d="M14 14 H26" stroke="var(--doodle-stroke)" strokeWidth="1.8" strokeLinecap="round" />
      </g>
      {/* Equalizer bars */}
      <g transform="translate(128, 174) rotate(-6)">
        <rect x="0" y="18" width="7" height="22" rx="3.5" fill="var(--doodle-stroke)" />
        <rect x="12" y="4" width="7" height="36" rx="3.5" fill="#FEE951" stroke="#1D1D1B" strokeWidth="1.8" />
        <rect x="24" y="12" width="7" height="28" rx="3.5" fill="var(--doodle-stroke)" />
        <rect x="36" y="22" width="7" height="18" rx="3.5" fill="var(--doodle-fill)" stroke="var(--doodle-stroke)" strokeWidth="1.8" />
      </g>
      {/* Tiny quarter note */}
      <g transform="translate(166, 26) rotate(16)">
        <ellipse cx="9" cy="30" rx="7" ry="5" fill="var(--doodle-stroke)" />
        <path d="M15 28 V4 C22 6, 26 12, 25 18" stroke="var(--doodle-stroke)" strokeWidth="2" strokeLinecap="round" />
      </g>
    </svg>
  );
}

function DoodlePileRight({ offset }: { offset: number }) {
  return (
    <svg
      viewBox="0 0 320 340"
      fill="none"
      aria-hidden="true"
      style={{ transform: `translate3d(0, ${offset * -0.22}px, 0)` }}
      className="doodle-pile w-[220px] sm:w-[290px] lg:w-[340px] h-auto select-none pointer-events-none"
    >
      {/* Vintage mic */}
      <g transform="translate(150, 72) rotate(16)">
        <rect x="12" y="0" width="32" height="50" rx="16" fill="#FEE951" stroke="#1D1D1B" strokeWidth="2.2" />
        <path d="M14 16 H42 M14 26 H42 M14 36 H42" stroke="#1D1D1B" strokeWidth="1.6" />
        <path d="M4 34 C4 62, 52 62, 52 34" stroke="var(--doodle-stroke)" strokeWidth="2.2" strokeLinecap="round" />
        <path d="M28 56 V78 M16 78 H40" stroke="var(--doodle-stroke)" strokeWidth="2.2" strokeLinecap="round" />
      </g>
      {/* Lyric sheet card */}
      <g transform="translate(48, 166) rotate(-10)">
        <rect x="0" y="0" width="84" height="106" rx="12" fill="var(--doodle-fill)" stroke="var(--doodle-stroke)" strokeWidth="2.2" />
        <rect x="12" y="18" width="52" height="8" rx="4" fill="#FEE951" stroke="#1D1D1B" strokeWidth="1.5" />
        <path d="M12 40 H68 M12 54 H58 M12 68 H64 M12 82 H44" stroke="var(--doodle-stroke)" strokeWidth="2" strokeLinecap="round" />
      </g>
      {/* Earbuds case */}
      <g transform="translate(166, 204) rotate(10)">
        <rect x="0" y="0" width="88" height="68" rx="26" fill="var(--doodle-fill)" stroke="var(--doodle-stroke)" strokeWidth="2.2" />
        <path d="M2 28 H86" stroke="var(--doodle-stroke)" strokeWidth="2" />
        <circle cx="44" cy="44" r="4" fill="#FEE951" stroke="#1D1D1B" strokeWidth="1.6" />
      </g>
      {/* Coffee mug */}
      <g transform="translate(230, 128) rotate(-12)">
        <path d="M6 12 H44 V42 C44 52, 6 52, 6 42 Z" fill="var(--doodle-fill)" stroke="var(--doodle-stroke)" strokeWidth="2.2" />
        <path d="M44 18 H54 C60 18, 60 36, 44 36" stroke="var(--doodle-stroke)" strokeWidth="2.2" strokeLinecap="round" />
        <path d="M18 4 C14 -2, 22 -4, 18 -10" stroke="var(--doodle-stroke)" strokeWidth="1.8" strokeLinecap="round" />
        <path d="M30 4 C26 -2, 34 -4, 30 -10" stroke="var(--doodle-stroke)" strokeWidth="1.8" strokeLinecap="round" />
      </g>
      {/* Crescent moon */}
      <path d="M72 52 C52 54, 44 78, 62 92 C78 104, 102 96, 100 78 C84 86, 68 72, 72 52 Z" fill="#FEE951" stroke="#1D1D1B" strokeWidth="2.2" strokeLinejoin="round" />
      {/* Play badge */}
      <g transform="translate(114, 134) rotate(8)">
        <circle cx="24" cy="24" r="22" fill="var(--doodle-fill)" stroke="var(--doodle-stroke)" strokeWidth="2.1" />
        <path d="M19 15 L34 24 L19 33 Z" fill="#FEE951" stroke="#1D1D1B" strokeWidth="1.9" strokeLinejoin="round" />
      </g>
      {/* Folder playlist */}
      <g transform="translate(106, 258) rotate(-6)">
        <path d="M0 10 C0 4, 4 0, 10 0 H30 L38 10 H72 C78 10, 82 14, 82 20 V52 C82 58, 78 62, 72 62 H10 C4 62, 0 58, 0 52 Z" fill="var(--sunken)" stroke="var(--doodle-stroke)" strokeWidth="2.2" />
        <path d="M28 32 H54 M28 42 H44" stroke="var(--doodle-stroke)" strokeWidth="2" strokeLinecap="round" />
      </g>
      {/* Four-point star */}
      <path d="M276 286 L280 298 L292 302 L280 306 L276 318 L272 306 L260 302 L272 298 Z" fill="#FEE951" stroke="#1D1D1B" strokeWidth="1.8" strokeLinejoin="round" />
    </svg>
  );
}

function NightListenerDoodle() {
  return (
    <svg viewBox="0 0 260 170" fill="none" aria-hidden="true" className="w-[210px] sm:w-[240px] h-auto select-none">
      <path d="M18 140 C58 124, 108 152, 158 134 C196 120, 224 134, 242 128" stroke="#F2F2ED" strokeWidth="2" strokeLinecap="round" opacity="0.55" />
      <path d="M72 112 C72 48, 178 48, 178 112" stroke="#F2F2ED" strokeWidth="2.4" strokeLinecap="round" />
      <path d="M84 112 C84 62, 166 62, 166 112" stroke="#F2F2ED" strokeWidth="1.4" strokeLinecap="round" opacity="0.5" />
      <rect x="56" y="96" width="26" height="44" rx="12" fill="#1D1D1B" stroke="#F2F2ED" strokeWidth="2.4" />
      <rect x="168" y="96" width="26" height="44" rx="12" fill="#1D1D1B" stroke="#F2F2ED" strokeWidth="2.4" />
      <g transform="translate(114, 20)">
        <ellipse cx="7" cy="24" rx="5.5" ry="4" stroke="#F2F2ED" strokeWidth="2" />
        <ellipse cx="29" cy="18" rx="5.5" ry="4" stroke="#F2F2ED" strokeWidth="2" />
        <path d="M12 22 V6 L34 0 V16" stroke="#F2F2ED" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
      </g>
      <circle cx="204" cy="54" r="8" fill="#FEE951" />
      <path d="M36 96 C28 106, 28 122, 36 132" stroke="#F2F2ED" strokeWidth="1.8" strokeLinecap="round" opacity="0.6" />
      <path d="M214 96 C222 106, 222 122, 214 132" stroke="#F2F2ED" strokeWidth="1.8" strokeLinecap="round" opacity="0.6" />
    </svg>
  );
}

function PerchedNoteDoodle() {
  return (
    <svg viewBox="0 0 64 48" fill="none" aria-hidden="true" className="w-14 h-auto select-none">
      <circle cx="48" cy="12" r="5" fill="#FEE951" />
      <ellipse cx="18" cy="36" rx="7" ry="5" fill="#1D1D1B" stroke="#F2F2ED" strokeWidth="2" />
      <path d="M24 34 V8 L40 14" stroke="#F2F2ED" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

function useScrollState() {
  const [scrollY, setScrollY] = useState(0);
  const [progress, setProgress] = useState(0);

  useEffect(() => {
    const onScroll = () => {
      const y = window.scrollY;
      const max = document.documentElement.scrollHeight - window.innerHeight;
      setScrollY(y);
      setProgress(max > 0 ? Math.min(1, Math.max(0, y / max)) : 0);
    };
    onScroll();
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  }, []);

  return { scrollY, progress };
}

function useInView<T extends HTMLElement>(threshold = 0.2) {
  const ref = useRef<T | null>(null);
  const [inView, setInView] = useState(false);

  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      setInView(true);
      return;
    }
    const io = new IntersectionObserver(
      (entries) => {
        if (entries[0]?.isIntersecting) {
          setInView(true);
          io.disconnect();
        }
      },
      { threshold }
    );
    io.observe(el);
    return () => io.disconnect();
  }, [threshold]);

  return { ref, inView };
}

export default function App() {
  const { scrollY, progress } = useScrollState();
  const [menuOpen, setMenuOpen] = useState(false);
  const [heroView, setHeroView] = useState(0);
  const [featureIdx, setFeatureIdx] = useState(0);
  const [openFaq, setOpenFaq] = useState<number | null>(0);
  const [showOtherAbis, setShowOtherAbis] = useState(false);
  const [copiedSha, setCopiedSha] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const [nightBlend, setNightBlend] = useState(0);

  // Theme mode: "auto" follows system prefers-color-scheme (handles Light, Dark & Android Force Dark cleanly)
  const [themePref, setThemePref] = useState<"auto" | "light" | "dark">("auto");
  const [systemDark, setSystemDark] = useState(false);

  useEffect(() => {
    const mq = window.matchMedia("(prefers-color-scheme: dark)");
    setSystemDark(mq.matches);
    const onChange = (e: MediaQueryListEvent) => setSystemDark(e.matches);
    mq.addEventListener("change", onChange);
    return () => mq.removeEventListener("change", onChange);
  }, []);

  const isEffectiveDark = themePref === "dark" || (themePref === "auto" && systemDark);

  const [manifest, setManifest] = useState<ReleaseManifest | null>(null);
  const [isLiveManifest, setIsLiveManifest] = useState(false);
  const [abiInfo, setAbiInfo] = useState<AbiDetection>({
    abi: null,
    supported: true,
    detected: false,
    confidence: "tidak-diketahui",
    summary: "Mendeteksi perangkat…",
    reason: "",
    note: "Mendeteksi arsitektur…",
  });

  const nightSectionRef = useRef<HTMLElement | null>(null);
  const toastTimer = useRef<number | null>(null);
  const heroPhoneRef = useRef<HTMLDivElement | null>(null);
  const { ref: popCardRef, inView: popCardInView } = useInView<HTMLDivElement>(0.22);

  useEffect(() => {
    const calc = () => {
      const el = nightSectionRef.current;
      if (!el) return;
      const rect = el.getBoundingClientRect();
      const vh = window.innerHeight;
      const start = vh * 0.78;
      const end = vh * 0.28;
      const raw = (start - rect.top) / (start - end);
      setNightBlend(Math.max(0, Math.min(1, raw)));
    };
    calc();
    window.addEventListener("scroll", calc, { passive: true });
    window.addEventListener("resize", calc);
    return () => {
      window.removeEventListener("scroll", calc);
      window.removeEventListener("resize", calc);
    };
  }, []);

  // When system/user is in dark mode OR scrolled into night section, nav & chrome use dark cream palette
  const isDarkNav = isEffectiveDark || nightBlend > 0.52;

  const showToast = (msg: string) => {
    setToast(msg);
    if (toastTimer.current) window.clearTimeout(toastTimer.current);
    toastTimer.current = window.setTimeout(() => setToast(null), 2200);
  };

  useEffect(() => {
    return () => {
      if (toastTimer.current) window.clearTimeout(toastTimer.current);
    };
  }, []);

  useEffect(() => {
    let cancelled = false;
    async function init() {
      let hints: AbiHints = {};
      try {
        const nav = navigator as Navigator & {
          userAgentData?: {
            getHighEntropyValues?: (keys: string[]) => Promise<AbiHints>;
          };
        };
        if (nav.userAgentData?.getHighEntropyValues) {
          hints = await nav.userAgentData.getHighEntropyValues([
            "architecture",
            "bitness",
            "platform",
            "platformVersion",
            "model",
            "mobile",
          ]);
        }
      } catch {
        // fallback UA + GPU + touch
      }
      const navAny = navigator as Navigator & { oscpu?: string };
      const pointerCoarse = (() => {
        try { return window.matchMedia("(pointer: coarse)").matches; } catch { return false; }
      })();
      const signals: AbiSignals = {
        webglRenderer: readWebglRenderer(),
        maxTouchPoints: navigator.maxTouchPoints || 0,
        navigatorPlatform: navigator.platform || "",
        oscpu: navAny.oscpu || "",
        pointerCoarse,
      };
      if (!cancelled) {
        setAbiInfo(detectAbi(hints, navigator.userAgent, signals));
      }

      try {
        const res = await fetch("/euristic/latest.json", { cache: "no-store" });
        if (!res.ok) throw new Error("unavailable");
        const data = (await res.json()) as ReleaseManifest;
        if (!cancelled && data?.versionName) {
          setManifest(data);
          setIsLiveManifest(true);
        }
      } catch {
        if (!cancelled) {
          setManifest(PREVIEW_MANIFEST);
          setIsLiveManifest(false);
        }
      }
    }
    init();
    return () => {
      cancelled = true;
    };
  }, []);

  const currentManifest = manifest ?? PREVIEW_MANIFEST;
  const recommendedAsset =
    abiInfo.abi ? currentManifest.assets[abiInfo.abi] ?? currentManifest.assets["arm64-v8a"] : undefined;

  const publishedDate = useMemo(() => {
    try {
      return new Date(currentManifest.publishedAt).toLocaleDateString("id-ID", {
        day: "numeric",
        month: "short",
        year: "numeric",
      });
    } catch {
      return "";
    }
  }, [currentManifest.publishedAt]);

  const handleCopySha = (abi: string, sha: string) => {
    const done = () => {
      setCopiedSha(abi);
      showToast(`SHA-256 ${abi} disalin`);
      window.setTimeout(() => setCopiedSha((c) => (c === abi ? null : c)), 1800);
    };
    if (navigator.clipboard?.writeText) {
      navigator.clipboard.writeText(sha).then(done).catch(() => {
        fallbackCopy(sha);
        done();
      });
    } else {
      fallbackCopy(sha);
      done();
    }
  };

  const fallbackCopy = (text: string) => {
    try {
      const ta = document.createElement("textarea");
      ta.value = text;
      ta.style.position = "fixed";
      ta.style.opacity = "0";
      document.body.appendChild(ta);
      ta.select();
      document.execCommand("copy");
      document.body.removeChild(ta);
    } catch {
      // ignore
    }
  };

  const handlePhoneMove = (e: React.MouseEvent<HTMLDivElement>) => {
    const el = heroPhoneRef.current;
    if (!el || window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    const rect = el.getBoundingClientRect();
    const x = (e.clientX - rect.left) / rect.width - 0.5;
    const y = (e.clientY - rect.top) / rect.height - 0.5;
    el.style.setProperty("--tilt-x", `${(-y * 6).toFixed(2)}deg`);
    el.style.setProperty("--tilt-y", `${(x * 8).toFixed(2)}deg`);
  };

  const resetPhoneMove = () => {
    const el = heroPhoneRef.current;
    if (!el) return;
    el.style.setProperty("--tilt-x", "0deg");
    el.style.setProperty("--tilt-y", "0deg");
  };

  const cycleTheme = () => {
    setThemePref((prev) => {
      const next = prev === "auto" ? "dark" : prev === "dark" ? "light" : "auto";
      showToast(
        next === "auto"
          ? "Tema: ikuti sistem"
          : next === "dark"
          ? "Tema: gelap"
          : "Tema: terang"
      );
      return next;
    });
  };

  const scrollTo = (id: string) => {
    setMenuOpen(false);
    const el = document.getElementById(id);
    if (el) el.scrollIntoView({ behavior: "smooth", block: "start" });
  };

  const activeFeature = FEATURE_TABS[featureIdx];
  const heroParallax = Math.min(scrollY, 640);

  return (
    <div
      data-theme={isEffectiveDark ? "dark" : "light"}
      className="euristic-root relative min-h-screen overflow-x-clip"
    >
      <style>{`
        @import url('https://fonts.googleapis.com/css2?family=Figtree:wght@500;600;700&family=Inter:wght@400;500;600&display=swap');

        :root {
          color-scheme: light dark;
          --accent: #FEE951;
          --action: #45502B;
          --night: #1D1D1B;
          --night-olive: #2B2C22;
          --cream: #F2F2ED;
          --ease-out: cubic-bezier(0.22, 1, 0.36, 1);
          --shadow-float:
            0 2px 3px rgba(29, 29, 27, 0.16),
            0 40px 80px rgba(29, 29, 27, 0.28),
            inset 0 1px 1px rgba(255, 255, 255, 0.22);
        }

        /* Light tokens (default) */
        .euristic-root[data-theme="light"] {
          color-scheme: light;
          --ink: #1D1D1B;
          --ink-soft: #5A5B48;
          --ink-muted: #55564B;
          --paper: #F6F7F4;
          --surface: #DBDBCF;
          --sunken: #E3E5D8;
          --border: rgba(104, 110, 78, 0.22);
          --rule: rgba(29, 29, 27, 0.08);
          --doodle-stroke: #1D1D1B;
          --doodle-fill: #F6F7F4;
          --day-grad: linear-gradient(
            #F6F7F4,
            #EDEFEC 14%,
            #F0F1EC 30%,
            #F3F2EB 45%,
            #EEF0E4 78%,
            #EBEEE1
          );
          --nav-bg: rgba(246, 247, 244, 0.68);
          --nav-border: rgba(29, 29, 27, 0.07);
          --nav-ink: #1D1D1B;
          --tab-bg: rgba(227, 229, 216, 0.72);
          --tab-border: rgba(29, 29, 27, 0.10);
          --tab-ink: #55564B;
          --tab-active-ink: #1D1D1B;
          --lens-bg: linear-gradient(180deg, rgba(255, 255, 255, 0.88), rgba(254, 233, 81, 0.72));
          --lens-border: rgba(255, 255, 255, 0.92);
          --lens-shadow: 0 6px 18px rgba(29, 29, 27, 0.14), inset 0 1px 1px rgba(255, 255, 255, 0.95), inset 0 -1px 2px rgba(29, 29, 27, 0.06);
        }

        /* Dark / Force-Dark safe tokens */
        .euristic-root[data-theme="dark"] {
          color-scheme: dark;
          --ink: #F2F2ED;
          --ink-soft: rgba(242, 242, 237, 0.72);
          --ink-muted: rgba(242, 242, 237, 0.58);
          --paper: #141512;
          --surface: #23241D;
          --sunken: #2A2B22;
          --border: rgba(242, 242, 237, 0.18);
          --rule: rgba(242, 242, 237, 0.10);
          --doodle-stroke: #E8E8DF;
          --doodle-fill: #1C1D18;
          --day-grad: linear-gradient(
            #141512,
            #171814 22%,
            #1A1B16 54%,
            #1D1D1B 100%
          );
          --nav-bg: rgba(20, 21, 18, 0.74);
          --nav-border: rgba(242, 242, 237, 0.10);
          --nav-ink: #F2F2ED;
          --tab-bg: rgba(242, 242, 237, 0.09);
          --tab-border: rgba(242, 242, 237, 0.16);
          --tab-ink: rgba(242, 242, 237, 0.72);
          --tab-active-ink: #1D1D1B;
          --lens-bg: linear-gradient(180deg, rgba(254, 233, 81, 0.96), rgba(244, 220, 62, 0.88));
          --lens-border: rgba(255, 255, 255, 0.55);
          --lens-shadow: 0 8px 22px rgba(0, 0, 0, 0.36), inset 0 1px 1px rgba(255, 255, 255, 0.65);
        }

        html {
          font-family: 'Inter', system-ui, -apple-system, sans-serif;
          scroll-behavior: smooth;
          -webkit-font-smoothing: antialiased;
        }

        .font-display {
          font-family: 'Figtree', 'Inter', system-ui, sans-serif;
          font-weight: 500;
          letter-spacing: -0.035em;
          line-height: 1.02;
        }

        .day-canvas {
          background: var(--day-grad);
          transition: background 320ms var(--ease-out);
        }

        .night-overlay {
          background: linear-gradient(180deg, #1D1D1B 0%, #20211B 48%, #2B2C22 100%);
          transition: opacity 160ms linear;
        }

        .glass-nav {
          height: 68px;
          backdrop-filter: saturate(1.5) blur(16px);
          -webkit-backdrop-filter: saturate(1.5) blur(16px);
          transition: background-color 320ms var(--ease-out), border-color 320ms var(--ease-out);
        }

        /* Liquid Glass Draggable Tab Bar */
        .lg-tab-track {
          padding: 4px;
          border-radius: 999px;
          backdrop-filter: blur(18px) saturate(1.6);
          -webkit-backdrop-filter: blur(18px) saturate(1.6);
          box-shadow: inset 0 1px 1px rgba(255, 255, 255, 0.18), 0 8px 24px rgba(0, 0, 0, 0.10);
          min-width: min(320px, calc(100vw - 40px));
        }
        .lg-tab-track--auto {
          background: var(--tab-bg);
          border: 1px solid var(--tab-border);
        }
        .lg-tab-track--dark {
          background: rgba(242, 242, 237, 0.09);
          border: 1px solid rgba(242, 242, 237, 0.16);
        }

        .lg-tab-lens {
          position: absolute;
          top: 4px;
          bottom: 4px;
          border-radius: 999px;
          pointer-events: none;
          backdrop-filter: blur(14px) saturate(1.8);
          -webkit-backdrop-filter: blur(14px) saturate(1.8);
          transition: transform 380ms var(--ease-out), box-shadow 260ms var(--ease-out), filter 260ms var(--ease-out);
          will-change: transform;
        }
        .lg-tab-lens.is-dragging {
          transition: transform 40ms linear, box-shadow 180ms var(--ease-out);
          filter: brightness(1.06);
        }
        .lg-tab-lens--auto {
          background: var(--lens-bg);
          border: 1px solid var(--lens-border);
          box-shadow: var(--lens-shadow);
        }
        .lg-tab-lens--dark {
          background: linear-gradient(180deg, rgba(254, 233, 81, 0.96), rgba(242, 217, 56, 0.88));
          border: 1px solid rgba(255, 255, 255, 0.58);
          box-shadow: 0 8px 24px rgba(0, 0, 0, 0.38), inset 0 1px 1.5px rgba(255, 255, 255, 0.7);
        }
        .lg-tab-lens.is-dragging::after {
          content: "";
          position: absolute;
          inset: -1px;
          border-radius: 999px;
          background: radial-gradient(circle at 50% 0%, rgba(255,255,255,0.65), transparent 65%);
          opacity: 0.9;
        }

        .lg-tab-item {
          padding: 9px 14px;
          font-size: 13.5px;
          border-radius: 999px;
          transition: color 220ms var(--ease-out), transform 220ms var(--ease-out);
        }
        .lg-tab-track--auto .lg-tab-item {
          color: var(--tab-ink);
        }
        .lg-tab-track--auto .lg-tab-item.is-active {
          color: var(--tab-active-ink);
          transform: scale(1.03);
        }
        .lg-tab-track--dark .lg-tab-item {
          color: rgba(242, 242, 237, 0.76);
        }
        .lg-tab-track--dark .lg-tab-item.is-active {
          color: #1D1D1B;
          transform: scale(1.03);
        }

        .hero-stagger {
          opacity: 0;
          transform: translateY(16px);
          animation: fadeUp 680ms var(--ease-out) forwards;
        }
        .hs-1 { animation-delay: 40ms; }
        .hs-2 { animation-delay: 110ms; }
        .hs-3 { animation-delay: 180ms; }
        .hs-4 { animation-delay: 250ms; }
        .hs-5 { animation-delay: 320ms; }

        @keyframes fadeUp {
          to { opacity: 1; transform: translateY(0); }
        }

        .doodle-pile {
          opacity: 0;
          animation: doodleSettle 820ms var(--ease-out) 220ms forwards;
          will-change: transform;
        }
        @keyframes doodleSettle {
          from { opacity: 0; translate: 0 28px; }
          to { opacity: 1; translate: 0 0; }
        }

        .phone-frame {
          border-radius: 44px;
          background: #141413;
          padding: 9px;
          box-shadow: var(--shadow-float);
          transform: perspective(1100px) rotateX(var(--tilt-x, 0deg)) rotateY(var(--tilt-y, 0deg));
          transition: transform 280ms var(--ease-out);
          will-change: transform;
        }

        .pop-card {
          box-shadow: var(--shadow-float);
          transform: translate3d(28px, 14px, 0) scale(0.76);
          opacity: 0;
          transition: transform 560ms var(--ease-out), opacity 460ms var(--ease-out);
        }
        .pop-card.is-in {
          transform: translate3d(0, 0, 0) scale(1);
          opacity: 1;
        }

        .screen-swap {
          animation: screenSwap 380ms var(--ease-out);
        }
        @keyframes screenSwap {
          from { opacity: 0.3; transform: scale(0.985) translateY(5px); }
          to { opacity: 1; transform: scale(1) translateY(0); }
        }

        .copy-swap {
          animation: copySwap 380ms var(--ease-out);
        }
        @keyframes copySwap {
          from { opacity: 0; transform: translateY(8px); }
          to { opacity: 1; transform: translateY(0); }
        }

        .accordion-panel {
          display: grid;
          grid-template-rows: 0fr;
          opacity: 0;
          transition: grid-template-rows 340ms var(--ease-out), opacity 280ms var(--ease-out);
        }
        .accordion-panel.is-open {
          grid-template-rows: 1fr;
          opacity: 1;
        }
        .accordion-inner {
          overflow: hidden;
        }

        .eyebrow-rule {
          width: 40px;
          height: 1px;
          display: inline-block;
        }

        .toast-pop {
          animation: toastPop 240ms var(--ease-out);
        }
        @keyframes toastPop {
          from { opacity: 0; transform: translate(-50%, 8px); }
          to { opacity: 1; transform: translate(-50%, 0); }
        }

        @media (prefers-reduced-motion: reduce) {
          html { scroll-behavior: auto; }
          .hero-stagger, .doodle-pile, .screen-swap, .copy-swap, .toast-pop {
            animation: none !important;
            opacity: 1 !important;
            transform: none !important;
            translate: none !important;
          }
          .phone-frame, .pop-card, .accordion-panel, .lg-tab-lens, .night-overlay {
            transition: none !important;
            transform: none !important;
            opacity: 1 !important;
          }
        }
      `}</style>

      {/* Fixed Day Background + Scroll Crossfade Night Layer */}
      <div className="fixed inset-0 -z-20 day-canvas pointer-events-none" />
      <div
        className="fixed inset-0 -z-10 night-overlay pointer-events-none"
        style={{ opacity: isEffectiveDark ? 1 : nightBlend }}
      />

      {/* Suasana Natal & Tahun Baru (musiman, canvas ringan) */}
      <HolidaySky />

      {/* Fixed Clock / Track Progress Ruler */}
      <aside
        aria-hidden="true"
        className="hidden md:flex fixed right-3 lg:right-5 top-1/2 -translate-y-1/2 z-30 flex-col items-end pointer-events-none select-none"
      >
        <div className="relative h-56 w-16 flex flex-col justify-between items-end pr-0.5">
          {Array.from({ length: 19 }).map((_, i) => (
            <span
              key={i}
              className={`block h-[1px] transition-colors duration-300 ${
                i % 6 === 0 ? "w-4" : i % 3 === 0 ? "w-2.5" : "w-1.5"
              }`}
              style={{
                backgroundColor: isDarkNav
                  ? "rgba(242, 242, 237, 0.34)"
                  : "rgba(29, 29, 27, 0.24)",
              }}
            />
          ))}
          <div
            className="absolute right-6 -translate-y-1/2 flex items-center gap-1.5 transition-all duration-150"
            style={{ top: `${Math.max(4, Math.min(96, progress * 100))}%` }}
          >
            <span
              className="text-[11px] font-medium tabular-nums px-2 py-0.5 rounded-full transition-colors duration-300"
              style={{
                backgroundColor: isDarkNav ? "rgba(242,242,237,0.12)" : "rgba(29,29,27,0.08)",
                color: isDarkNav ? "#F2F2ED" : "#1D1D1B",
              }}
            >
              {fmtClock(progress)}
            </span>
            <span className="w-2 h-2 rounded-full bg-[#FEE951] ring-1 ring-[#1D1D1B]/30" />
          </div>
        </div>
      </aside>

      {/* SECTION 1 — STICKY GLASS NAV */}
      <header
        className="glass-nav fixed top-0 inset-x-0 z-40"
        style={{
          backgroundColor: isDarkNav
            ? "rgba(20, 21, 18, 0.74)"
            : "rgba(246, 247, 244, 0.68)",
          borderBottom: isDarkNav
            ? "1px solid rgba(242, 242, 237, 0.10)"
            : "1px solid rgba(29, 29, 27, 0.07)",
        }}
      >
        <div className="mx-auto max-w-[1200px] h-full px-5 sm:px-8 flex items-center justify-between">
          <button
            type="button"
            onClick={() => window.scrollTo({ top: 0, behavior: "smooth" })}
            className="flex items-center gap-2.5 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#FEE951] rounded-lg"
          >
<EuristicLogo className={`w-7 h-7 shrink-0 transition-colors duration-300 ${isDarkNav ? "text-[#F2F2ED]" : "text-[#1D1D1B]"}`} />
            <span
              className="font-display text-[21px] font-bold tracking-[-0.04em] transition-colors duration-300"
              style={{ color: isDarkNav ? "#F2F2ED" : "#1D1D1B" }}
            >
              euristic
            </span>
          </button>

          <nav className="hidden md:flex items-center gap-6">
            {[
              { label: "Layar lirik", id: "lirik" },
              { label: "Fitur", id: "fitur" },
              { label: "Unduh", id: "unduh" },
              { label: "FAQ", id: "faq" },
            ].map((item) => (
              <button
                key={item.id}
                type="button"
                onClick={() => scrollTo(item.id)}
                className="text-[14px] font-medium transition-opacity hover:opacity-65"
                style={{ color: isDarkNav ? "#F2F2ED" : "#1D1D1B" }}
              >
                {item.label}
              </button>
            ))}

            {/* Theme cycle button (Auto / Dark / Light) */}
            <button
              type="button"
              onClick={cycleTheme}
              aria-label="Ganti mode tema"
              title={
                themePref === "auto"
                  ? "Tema: Otomatis sistem"
                  : themePref === "dark"
                  ? "Tema: Gelap"
                  : "Tema: Terang"
              }
              className="inline-flex items-center justify-center w-9 h-9 rounded-full border transition-colors"
              style={{
                borderColor: isDarkNav ? "rgba(242,242,237,0.2)" : "rgba(29,29,27,0.14)",
                color: isDarkNav ? "#F2F2ED" : "#1D1D1B",
              }}
            >
              {isEffectiveDark ? <Moon className="w-4 h-4" /> : <Sun className="w-4 h-4" />}
            </button>

            <button
              type="button"
              onClick={() => scrollTo("unduh")}
              className="inline-flex items-center gap-2 rounded-full px-4 py-2 text-[13px] font-medium transition-all duration-200 active:scale-[0.97]"
              style={{
                backgroundColor: isDarkNav ? "#F2F2ED" : "#1D1D1B",
                color: isDarkNav ? "#1D1D1B" : "#F6F7F4",
              }}
            >
              <Download className="w-3.5 h-3.5" />
              Unduh APK
            </button>
          </nav>

          <div className="md:hidden flex items-center gap-2">
            <button
              type="button"
              onClick={cycleTheme}
              aria-label="Ganti mode tema"
              className="inline-flex items-center justify-center w-9 h-9 rounded-full border transition-colors"
              style={{
                borderColor: isDarkNav ? "rgba(242,242,237,0.22)" : "rgba(29,29,27,0.14)",
                color: isDarkNav ? "#F2F2ED" : "#1D1D1B",
              }}
            >
              {isEffectiveDark ? <Moon className="w-4 h-4" /> : <Sun className="w-4 h-4" />}
            </button>
            <button
              type="button"
              aria-label="Menu"
              onClick={() => setMenuOpen((o) => !o)}
              className="inline-flex items-center justify-center w-9 h-9 rounded-full border transition-colors"
              style={{
                borderColor: isDarkNav ? "rgba(242,242,237,0.22)" : "rgba(29,29,27,0.14)",
                color: isDarkNav ? "#F2F2ED" : "#1D1D1B",
              }}
            >
              {menuOpen ? <X className="w-4 h-4" /> : <Menu className="w-4 h-4" />}
            </button>
          </div>
        </div>

        {/* Mobile Dropdown */}
        <div
          className={`accordion-panel md:hidden ${menuOpen ? "is-open" : ""}`}
          style={{
            backgroundColor: isDarkNav ? "#141512" : "#F6F7F4",
            borderBottom: menuOpen
              ? isDarkNav
                ? "1px solid rgba(242,242,237,0.1)"
                : "1px solid rgba(29,29,27,0.08)"
              : "none",
          }}
        >
          <div className="accordion-inner px-5 py-3 flex flex-col gap-1">
            {[
              { label: "Layar lirik", id: "lirik" },
              { label: "Fitur", id: "fitur" },
              { label: "Unduh", id: "unduh" },
              { label: "FAQ", id: "faq" },
            ].map((item) => (
              <button
                key={item.id}
                type="button"
                onClick={() => scrollTo(item.id)}
                className="text-left py-2.5 text-[15px] font-medium"
                style={{ color: isDarkNav ? "#F2F2ED" : "#1D1D1B" }}
              >
                {item.label}
              </button>
            ))}
          </div>
        </div>
      </header>

      <main>
        {/* SECTION 2 — HERO */}
        <section className="relative pt-[108px] sm:pt-[132px] pb-16 sm:pb-24 px-5 overflow-hidden">
          <div className="mx-auto max-w-[920px] text-center relative z-10">
            <HolidayGreeting />
            <h1
              className="hero-stagger hs-1 font-display text-[clamp(2.55rem,6.5vw,4rem)]"
              style={{ color: "var(--ink)" }}
            >
              Lirik menyala,
              <br />
              <span style={{ color: "var(--ink-muted)" }}>pas di tiap kata.</span>
            </h1>

            <p
              className="hero-stagger hs-2 mx-auto mt-5 text-[16px] leading-[1.55] max-w-[360px]"
              style={{ color: "var(--ink-soft)" }}
            >
              YouTube Music, berkas lokal, dan offline dalam satu pustaka. Tanpa iklan, APK sekitar 19 MB.
            </p>

            <div className="hero-stagger hs-3 mt-8 flex flex-wrap items-center justify-center gap-3">
              <button
                type="button"
                onClick={() => scrollTo("unduh")}
                className="inline-flex items-center gap-2.5 h-[52px] px-6 rounded-full text-[15px] font-medium transition-all duration-200 hover:opacity-90 active:scale-[0.97]"
                style={{
                  backgroundColor: isEffectiveDark ? "#F2F2ED" : "#1D1D1B",
                  color: isEffectiveDark ? "#1D1D1B" : "#F6F7F4",
                }}
              >
                <Download className="w-4 h-4" />
                Unduh untuk Android
              </button>
              <button
                type="button"
                onClick={() => scrollTo("lirik")}
                className="inline-flex items-center gap-2 h-[52px] px-6 rounded-full border bg-transparent text-[15px] font-medium transition-all duration-200 active:scale-[0.97]"
                style={{
                  borderColor: "var(--border)",
                  color: "var(--ink)",
                }}
              >
                Lihat cara kerjanya
                <ArrowRight className="w-4 h-4" />
              </button>
            </div>

            <p
              className="hero-stagger hs-4 mt-4 text-[13px]"
              style={{ color: "var(--ink-soft)" }}
            >
              Gratis, tanpa langganan. Bukan versi uji coba. · v{currentManifest.versionName} · Android 8.0+
            </p>
          </div>

          {/* Center Phone + Flanking Doodle Piles */}
          <div className="relative mx-auto max-w-[1200px] mt-10 sm:mt-14 flex items-end justify-center">
            <div className="hidden sm:block absolute left-0 lg:left-2 bottom-2 z-0">
              <DoodlePileLeft offset={heroParallax} />
            </div>

            <div
              className="hero-stagger hs-5 relative z-20 flex flex-col items-center w-full"
              onMouseMove={handlePhoneMove}
              onMouseLeave={resetPhoneMove}
            >
              <div
                ref={heroPhoneRef}
                className="phone-frame w-[252px] sm:w-[296px]"
              >
                <div className="relative rounded-[35px] overflow-hidden bg-[#0D0D0D]">
                  <img
                    key={HERO_VIEWS[heroView].id}
                    src={HERO_VIEWS[heroView].img}
                    alt={HERO_VIEWS[heroView].alt}
                    className="screen-swap w-full h-auto block select-none"
                    draggable={false}
                  />
                </div>
              </div>

              {/* Draggable Liquid Glass Tab Bar */}
              <div className="mt-7 z-20 flex flex-col items-center gap-2">
                <LiquidGlassTabBar
                  ariaLabel="Pilih layar pratinjau"
                  items={HERO_VIEWS}
                  activeIndex={heroView}
                  onChange={setHeroView}
                  variant="auto"
                />
                <span className="text-[11.5px]" style={{ color: "var(--ink-muted)" }}>
                  Geser atau ketuk untuk ganti layar
                </span>
              </div>
            </div>

            <div className="hidden sm:block absolute right-0 lg:right-2 bottom-2 z-0">
              <DoodlePileRight offset={heroParallax} />
            </div>
          </div>
        </section>

        {/* SECTION 3 — NIGHT FALLS (LAYAR LIRIK) */}
        <section
          id="lirik"
          ref={nightSectionRef}
          className="scroll-mt-20 relative pt-24 sm:pt-36 pb-20 sm:pb-28 px-5 sm:px-8 text-[#F2F2ED]"
        >
          <div className="mx-auto max-w-[1120px] grid lg:grid-cols-[1fr_1.02fr] gap-14 lg:gap-12 items-center">
            <div>
              <div className="flex items-center gap-3 text-[11px] uppercase tracking-[0.12em] text-[#F2F2ED]/60 mb-5">
                <span className="eyebrow-rule bg-[#F2F2ED]/35" />
                <span>Layar lirik</span>
              </div>

              <h2 className="font-display text-[clamp(2.35rem,5vw,3.3rem)] text-[#F2F2ED]">
                Lihat baris berikutnya
                <br />
                <span className="text-[#F2F2ED]/60">sebelum dinyanyikan.</span>
              </h2>

              <p className="mt-6 text-[16px] leading-[1.65] text-[#F2F2ED]/75 max-w-[40ch]">
                Begitu lagu mulai, liriknya langsung dicari sendiri. Kalau tersedia versi per kata, setiap kata menyala tepat saat dinyanyikan. Baris aktif selalu berada di tengah layar, lengkap dengan terjemahan di bawahnya.
              </p>

              <div className="mt-9">
                <NightListenerDoodle />
              </div>
            </div>

            <div ref={popCardRef} className="relative flex justify-center lg:justify-end pt-10">
              <div className="relative">
                <div className="absolute -top-11 right-8 z-20 pointer-events-none">
                  <PerchedNoteDoodle />
                </div>

                <div className="phone-frame w-[236px] sm:w-[258px]">
                  <div className="rounded-[35px] overflow-hidden bg-[#0D0D0D]">
                    <img
                      src={IMG_LIRIK}
                      alt="Lirik per kata Euristic"
                      className="w-full h-auto block"
                    />
                  </div>
                </div>

                <div
                  className={`pop-card ${
                    popCardInView ? "is-in" : ""
                  } absolute -left-4 sm:-left-28 lg:-left-36 bottom-12 sm:bottom-16 z-30 w-[236px] sm:w-[276px] rounded-[24px] bg-[#DBDBCF] text-[#1D1D1B] p-5 border border-[#1D1D1B]/10`}
                >
                  <div className="flex items-center justify-between text-[12px] text-[#55564B]">
                    <span className="font-medium uppercase tracking-[0.08em]">
                      Per kata · Aktif
                    </span>
                    <span className="w-7 h-7 rounded-full bg-[#FEE951] flex items-center justify-center text-[#1D1D1B] font-semibold">
                      +
                    </span>
                  </div>

                  <div className="mt-4 font-display text-[22px] sm:text-[24px] leading-[1.15] text-[#1D1D1B]">
                    Pagi datang{" "}
                    <span className="bg-[#FEE951] px-1 rounded-md">membawa</span>{" "}
                    cahaya
                  </div>
                  <p className="mt-1.5 text-[13px] text-[#5A5B48]">
                    Morning comes bringing light
                  </p>

                  <div className="mt-4 pt-3 border-t border-[#1D1D1B]/10 flex items-baseline justify-between text-[#1D1D1B]">
                    <span className="text-[12px] text-[#55564B]">Laju layar</span>
                    <span className="font-display text-[28px] leading-none tabular-nums">
                      120 <span className="text-[13px] font-sans text-[#55564B]">fps</span>
                    </span>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* INTERACTIVE FEATURE SWITCHER */}
        <section
          id="fitur"
          className="scroll-mt-20 py-20 sm:py-24 px-5 sm:px-8 text-[#F2F2ED] border-t border-[#F2F2ED]/10"
        >
          <div className="mx-auto max-w-[1120px]">
            <div className="flex flex-col md:flex-row md:items-end justify-between gap-6 mb-10">
              <div>
                <div className="flex items-center gap-3 text-[11px] uppercase tracking-[0.12em] text-[#F2F2ED]/60 mb-4">
                  <span className="eyebrow-rule bg-[#F2F2ED]/35" />
                  <span>Tiga hal utama</span>
                </div>
                <h2 className="font-display text-[clamp(2rem,4.2vw,2.9rem)] text-[#F2F2ED]">
                  Dirancang untuk dipakai{" "}
                  <span className="text-[#F2F2ED]/60">tiap hari.</span>
                </h2>
              </div>

              <LiquidGlassTabBar
                ariaLabel="Pilih fitur utama"
                items={FEATURE_TABS}
                activeIndex={featureIdx}
                onChange={setFeatureIdx}
                variant="dark"
              />
            </div>

            <div className="rounded-[28px] bg-[#24251E]/90 border border-[#F2F2ED]/10 p-6 sm:p-10 grid lg:grid-cols-[1.05fr_0.95fr] gap-10 items-center">
              <div key={`copy-${activeFeature.id}`} className="copy-swap">
                <div className="text-[12px] uppercase tracking-[0.12em] text-[#F2F2ED]/55 mb-3">
                  {activeFeature.num} — {activeFeature.label}
                </div>
                <h3 className="font-display text-[clamp(1.75rem,3.4vw,2.4rem)] text-[#F2F2ED]">
                  {activeFeature.titleLead}{" "}
                  <span className="text-[#F2F2ED]/60">{activeFeature.titleFade}</span>
                </h3>
                <p className="mt-4 text-[16px] leading-[1.65] text-[#F2F2ED]/75 max-w-[42ch]">
                  {activeFeature.body}
                </p>
                <p className="mt-6 text-[13px] text-[#F2F2ED]/55">
                  {activeFeature.meta}
                </p>
              </div>

              <div className="flex justify-center">
                <div className="phone-frame w-[220px] sm:w-[244px]">
                  <div className="rounded-[35px] overflow-hidden bg-[#0D0D0D]">
                    <img
                      key={`img-${activeFeature.id}`}
                      src={activeFeature.image}
                      alt={activeFeature.alt}
                      className="screen-swap w-full h-auto block"
                    />
                  </div>
                </div>
              </div>
            </div>

            <div className="mt-12 grid sm:grid-cols-2 gap-x-12">
              {EXTRAS.map((item) => (
                <div
                  key={item.title}
                  className="py-4 border-b border-[#F2F2ED]/10 flex flex-col sm:flex-row sm:items-baseline justify-between gap-1"
                >
                  <span className="text-[15px] font-medium text-[#F2F2ED]">
                    {item.title}
                  </span>
                  <span className="text-[13.5px] text-[#F2F2ED]/60 sm:text-right">
                    {item.detail}
                  </span>
                </div>
              ))}
            </div>
          </div>
        </section>

        {/* SECTION 4 — DOWNLOAD (WITH MULTI-SIGNAL ABI DETECTION) */}
        <section
          id="unduh"
          className="scroll-mt-20 py-20 sm:py-24 px-5 sm:px-8 text-[#F2F2ED] border-t border-[#F2F2ED]/10"
        >
          <div className="mx-auto max-w-[960px]">
            <div className="flex items-center gap-3 text-[11px] uppercase tracking-[0.12em] text-[#F2F2ED]/60 mb-4">
              <span className="eyebrow-rule bg-[#F2F2ED]/35" />
              <span>Unduh</span>
            </div>
            <h2 className="font-display text-[clamp(2.1rem,4.5vw,3rem)] text-[#F2F2ED] mb-8">
              Ambil rilis terbaru{" "}
              <span className="text-[#F2F2ED]/60">tanpa perantara.</span>
            </h2>

            <div
              className="rounded-[28px] bg-[#DBDBCF] text-[#1D1D1B] p-6 sm:p-9"
              style={{ boxShadow: "var(--shadow-float)" }}
            >
              <div className="flex flex-wrap items-center justify-between gap-3 pb-5 border-b border-[#1D1D1B]/10 text-[13.5px] text-[#55564B]">
                <div className="flex flex-wrap items-center gap-x-5 gap-y-1 tabular-nums">
                  <span>
                    Versi <strong className="text-[#1D1D1B]">v{currentManifest.versionName}</strong>{" "}
                    (kode {currentManifest.versionCode})
                  </span>
                  <span>Android 8.0+</span>
                  <span className="font-mono text-[12px]">com.app.euristic</span>
                </div>
                <span className="inline-flex items-center gap-1.5 text-[12px] font-medium px-3 py-1 rounded-full bg-[#E3E5D8] text-[#1D1D1B]">
                  <span
                    className="w-1.5 h-1.5 rounded-full"
                    style={{ backgroundColor: isLiveManifest ? "#45502B" : "#1D1D1B" }}
                  />
                  {isLiveManifest ? `Live · ${publishedDate}` : "Data pratinjau"}
                </span>
              </div>

              {abiInfo.supported && abiInfo.abi && recommendedAsset ? (
                <div className="mt-6 flex flex-col sm:flex-row sm:items-center justify-between gap-6">
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-2 mb-2">
                      <span className="inline-flex items-center gap-1 text-[11px] font-semibold uppercase tracking-[0.08em] px-2.5 py-1 rounded-full bg-[#FEE951] text-[#1D1D1B]">
                        <ShieldCheck className="w-3.5 h-3.5" />
                        {abiInfo.confidence === "pasti" ? "Cocok untuk HP ini" : "Rekomendasi"}
                      </span>
                      <span className="font-mono text-[12.5px] text-[#1D1D1B]">
                        {abiInfo.abi}
                      </span>
                      <span className="text-[13px] text-[#5A5B48] tabular-nums">
                        {fmtMB(recommendedAsset.size)}
                      </span>
                    </div>
                    <div className="font-display text-[22px] sm:text-[26px] text-[#1D1D1B] break-all">
                      {recommendedAsset.fileName}
                    </div>
                    <div className="mt-2 flex items-center gap-2 text-[12px] text-[#55564B] font-mono">
                      <span className="truncate max-w-[340px]">
                        SHA-256: {recommendedAsset.sha256}
                      </span>
                      <button
                        type="button"
                        onClick={() => handleCopySha(abiInfo.abi!, recommendedAsset.sha256)}
                        aria-label="Salin SHA-256"
                        className="p-1 rounded hover:bg-[#1D1D1B]/10 transition-colors"
                      >
                        {copiedSha === abiInfo.abi ? (
                          <Check className="w-3.5 h-3.5 text-[#45502B]" />
                        ) : (
                          <Copy className="w-3.5 h-3.5" />
                        )}
                      </button>
                    </div>
                  </div>

                  <a
                    href={recommendedAsset.url}
                    target={isLiveManifest ? undefined : "_blank"}
                    rel={isLiveManifest ? undefined : "noopener noreferrer"}
                    className="shrink-0 inline-flex items-center justify-center gap-2 h-[52px] px-6 rounded-full bg-[#1D1D1B] text-[#F6F7F4] text-[15px] font-medium transition-all duration-200 hover:opacity-90 active:scale-[0.97]"
                  >
                    <Download className="w-4 h-4" />
                    Unduh APK
                  </a>
                </div>
              ) : (
                <div className="mt-6 rounded-2xl bg-[#E3E5D8] p-5 flex items-start gap-3.5">
                  <AlertCircle className="w-5 h-5 text-[#1D1D1B] shrink-0 mt-0.5" />
                  <div>
                    <div className="font-semibold text-[15.5px] text-[#1D1D1B]">
                      Maaf, Euristic belum bisa dideteksi otomatis untuk perangkat ini
                    </div>
                    <p className="mt-1 text-[14px] text-[#55564B]">{abiInfo.reason}</p>
                  </div>
                </div>
              )}

              <p className="mt-4 text-[13px] text-[#5A5B48]">{abiInfo.summary}</p>

              {/* Expandable other ABIs */}
              <div className="mt-5 pt-4 border-t border-[#1D1D1B]/10">
                <button
                  type="button"
                  onClick={() => setShowOtherAbis((v) => !v)}
                  className="inline-flex items-center gap-1.5 text-[14px] font-medium text-[#1D1D1B] hover:opacity-70 transition-opacity"
                >
                  {abiInfo.supported ? "Perangkat lain" : "Pilih arsitektur manual"}
                  <ChevronDown
                    className={`w-4 h-4 transition-transform duration-300 ${
                      showOtherAbis ? "rotate-180" : ""
                    }`}
                  />
                </button>

                <div className={`accordion-panel ${showOtherAbis ? "is-open" : ""}`}>
                  <div className="accordion-inner">
                    <div className="mt-3 divide-y divide-[#1D1D1B]/10">
                      {ABI_ORDER.filter((abi) => abi !== abiInfo.abi).map((abi) => {
                        const asset = currentManifest.assets[abi];
                        if (!asset) return null;
                        return (
                          <div
                            key={abi}
                            className="py-3.5 flex flex-col sm:flex-row sm:items-center justify-between gap-2 text-[14px]"
                          >
                            <div className="min-w-0">
                              <div className="font-medium text-[#1D1D1B]">
                                {asset.fileName}{" "}
                                <span className="font-mono text-[12px] text-[#55564B] ml-1">
                                  {abi}
                                </span>
                              </div>
                              <div className="font-mono text-[11.5px] text-[#5A5B48] truncate max-w-[320px]">
                                {asset.sha256}
                              </div>
                            </div>
                            <div className="flex items-center gap-4 shrink-0">
                              <span className="text-[#5A5B48] tabular-nums">
                                {fmtMB(asset.size)}
                              </span>
                              <a
                                href={asset.url}
                                target={isLiveManifest ? undefined : "_blank"}
                                rel={isLiveManifest ? undefined : "noopener noreferrer"}
                                className="inline-flex items-center gap-1 font-medium text-[#1D1D1B] underline underline-offset-4 decoration-[#1D1D1B]/30 hover:decoration-[#1D1D1B]"
                              >
                                Unduh
                                <ArrowUpRight className="w-3.5 h-3.5" />
                              </a>
                            </div>
                          </div>
                        );
                      })}
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* SECTION 5 — FAQ */}
        <section
          id="faq"
          className="scroll-mt-20 py-16 sm:py-24 px-5 sm:px-8 text-[#F2F2ED] border-t border-[#F2F2ED]/10"
        >
          <div className="mx-auto max-w-[960px] grid md:grid-cols-[0.75fr_1.25fr] gap-10">
            <div>
              <div className="flex items-center gap-3 text-[11px] uppercase tracking-[0.12em] text-[#F2F2ED]/60 mb-4">
                <span className="eyebrow-rule bg-[#F2F2ED]/35" />
                <span>FAQ</span>
              </div>
              <h2 className="font-display text-[clamp(1.9rem,3.6vw,2.5rem)] text-[#F2F2ED]">
                Yang sering ditanyakan.
              </h2>
            </div>

            <div className="divide-y divide-[#F2F2ED]/12 border-y border-[#F2F2ED]/12">
              {FAQS.map((item, idx) => {
                const open = openFaq === idx;
                return (
                  <div key={item.q}>
                    <button
                      type="button"
                      onClick={() => setOpenFaq(open ? null : idx)}
                      className="w-full py-5 flex items-center justify-between gap-4 text-left"
                    >
                      <span className="text-[16px] font-medium text-[#F2F2ED]">
                        {item.q}
                      </span>
                      <Plus
                        className={`w-4 h-4 shrink-0 text-[#F2F2ED]/65 transition-transform duration-300 ${
                          open ? "rotate-45" : ""
                        }`}
                      />
                    </button>
                    <div className={`accordion-panel ${open ? "is-open" : ""}`}>
                      <div className="accordion-inner">
                        <p className="pb-5 text-[15px] leading-[1.6] text-[#F2F2ED]/70 max-w-[50ch]">
                          {item.a}
                        </p>
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          </div>
        </section>

        {/* SUPPORT & FOOTER */}
        <footer className="px-5 sm:px-8 pt-6 pb-16 text-[#F2F2ED]">
          <div className="mx-auto max-w-[960px]">
            <div className="rounded-[24px] bg-[#24251E] border border-[#F2F2ED]/10 p-6 sm:p-8 flex flex-col sm:flex-row sm:items-center justify-between gap-5 mb-10">
              <div>
                <h3 className="font-display text-[22px] text-[#F2F2ED]">
                  Dukung pengembangannya
                </h3>
                <p className="mt-1 text-[14.5px] text-[#F2F2ED]/65">
                  Euristic gratis tanpa iklan, dibuat oleh Xbibz Official Technology ID.
                </p>
              </div>
              <a
                href="https://sociabuzz.com/xbibzofficial"
                target="_blank"
                rel="noopener noreferrer"
                className="shrink-0 inline-flex items-center justify-center gap-2 h-[48px] px-5 rounded-full bg-[#FEE951] text-[#1D1D1B] text-[14.5px] font-medium transition-all duration-200 hover:opacity-90 active:scale-[0.97]"
              >
                <Heart className="w-4 h-4" />
                Sociabuzz
              </a>
            </div>

            <div className="pt-6 border-t border-[#F2F2ED]/10 flex flex-col sm:flex-row sm:items-center justify-between gap-4 text-[13.5px] text-[#F2F2ED]/60">
              <div className="flex items-center gap-2.5">
                <EuristicLogo className="w-6 h-6 shrink-0 text-[#F2F2ED]" />
                <span>
                  <strong className="text-[#F2F2ED] font-medium">euristic</strong> · Xbibz Official Technology ID
                </span>
              </div>
              <div className="flex flex-wrap items-center gap-x-6 gap-y-2">
                <a
                  href="https://github.com/XbibzOfficial777"
                  target="_blank"
                  rel="noopener noreferrer"
                  className="hover:text-[#F2F2ED] transition-colors"
                >
                  GitHub
                </a>
                <a href="/euristic/latest.json" className="hover:text-[#F2F2ED] transition-colors">
                  Manifest rilis
                </a>
                <a href="/health" className="hover:text-[#F2F2ED] transition-colors">
                  Status server
                </a>
              </div>
            </div>
          </div>
        </footer>
      </main>

      {/* Toast */}
      {toast && (
        <div
          role="status"
          className="toast-pop fixed bottom-6 left-1/2 -translate-x-1/2 z-50 inline-flex items-center gap-2 rounded-full bg-[#1D1D1B] border border-[#F2F2ED]/20 px-4 py-2.5 text-[13.5px] font-medium text-[#F2F2ED] shadow-2xl"
        >
          <Check className="w-4 h-4 text-[#FEE951]" />
          {toast}
        </div>
      )}
    </div>
  );
}
