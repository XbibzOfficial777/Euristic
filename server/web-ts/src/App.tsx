import React, { useEffect, useMemo, useRef, useState } from "react";
import {
  ArrowUpRight,
  Check,
  ChevronDown,
  Copy,
  Download,
  Flame,
  Heart,
  Image as ImageIcon,
  Layers,
  ListMusic,
  Menu,
  Music2,
  Plus,
  ShieldCheck,
  SlidersHorizontal,
  Sparkles,
  Users,
  WifiOff,
  X,
  Bell,
  Car,
  Globe,
  HardDrive,
  RefreshCw,
} from "lucide-react";

import { ABI_ORDER, detectAbi, type AbiDetection, type AbiHints, type AbiKey } from "./lib/abi";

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

interface FeatureItem {
  id: string;
  num: string;
  tab: string;
  title: string;
  desc: string;
  points: string[];
  image: string;
  alt: string;
}

interface CapabilityItem {
  icon: React.ComponentType<{ className?: string }>;
  title: string;
  desc: string;
}

interface FaqItem {
  q: string;
  a: string;
}

const IMG_LOGO = "/web/logo.webp";
const IMG_BERANDA = "/web/beranda.webp";
const IMG_LIRIK = "/web/lirik.webp";
const IMG_CARI = "/web/cari.webp";

// Fallback bila manifest live tidak terjangkau: TANPA versi/ukuran
// hardcoded — website selalu menampilkan versi dari latest.json live.
const PREVIEW_MANIFEST: ReleaseManifest = {
  versionName: "—",
  versionCode: 0,
  publishedAt: "",
  assets: Object.fromEntries(
    ["arm64-v8a", "armeabi-v7a", "x86_64", "x86"].map((abi) => [
      abi,
      {
        fileName: `Euristic-${abi}.apk`,
        size: 0,
        sha256: "Menunggu manifest resmi dari /euristic/latest.json",
        url: "https://euristic.xbibzsubdo.web.id/euristic/latest.json",
      },
    ]),
  ),
};

const fmtMB = (bytes: number): string =>
  `${(bytes / 1048576).toFixed(1).replace(".", ",")} MB`;

const FEATURES: FeatureItem[] = [
  {
    id: "lyrics",
    num: "01",
    tab: "Lirik per kata",
    title: "Menyala tepat di tiap kata.",
    desc: "Lirik dicari otomatis saat lagu diputar—prioritas per kata, lalu per baris, hingga teks biasa lengkap dengan terjemahan di tengah layar.",
    points: ["Sinkron per kata", "Terjemahan di bawah baris", "Auto-center"],
    image: IMG_LIRIK,
    alt: "Tampilan lirik per kata di Euristic",
  },
  {
    id: "glass",
    num: "02",
    tab: "Kaca cair",
    title: "Fisika sentuhan, sampai 120 Hz.",
    desc: "Navigasi dan mini player membiaskan konten di belakangnya. Responsif mengikuti tekanan jari, memantul halus dengan pegas, dan diam hemat daya saat idle.",
    points: ["Refraksi real-time", "Adaptif hingga 120 fps", "Hemat baterai"],
    image: IMG_BERANDA,
    alt: "Tampilan beranda kaca cair di Euristic",
  },
  {
    id: "search",
    num: "03",
    tab: "Cari & impor",
    title: "Satu kolom untuk lagu, podcast, tautan.",
    desc: "Saran muncul selagi mengetik. Chip Lagu dan Podcast terpisah rapi. Tempel tautan Spotify, Apple Music, atau YouTube Music untuk impor langsung.",
    points: ["Chip terpisah", "Impor 3 platform", "Tanpa duplikat"],
    image: IMG_CARI,
    alt: "Tampilan pencarian Euristic",
  },
];

const CAPABILITIES: CapabilityItem[] = [
  {
    icon: Users,
    title: "Dengar Bersama",
    desc: "Sinkron putar, jeda, dan posisi lagu lewat kode sesi bareng teman.",
  },
  {
    icon: Sparkles,
    title: "Titik Temu",
    desc: "Racikan selera otomatis dari riwayat putar nyata kamu dan teman.",
  },
  {
    icon: ImageIcon,
    title: "Poster Lagu",
    desc: "Kartu lagu melayang di atas foto/video galeri, siap ekspor ke status.",
  },
  {
    icon: ListMusic,
    title: "Impor Playlist",
    desc: "Spotify, Apple Music, dan YouTube Music masuk satu pustaka bertanda.",
  },
  {
    icon: WifiOff,
    title: "Ringan & Hemat Data",
    desc: "APK split sekitar 19 MB dengan kualitas audio Otomatis mengikuti jaringan.",
  },
  {
    icon: Bell,
    title: "Notifikasi Rilis",
    desc: "Ikuti artis favorit. Langsung dapat kabar lengkap dengan sampul rilis baru.",
  },
];

const EXTRAS: { icon: React.ComponentType<{ className?: string }>; label: string; detail: string }[] = [
  { icon: SlidersHorizontal, label: "Equalizer & AutoEq", detail: "Preset bawaan plus pintasan equalizer sistem" },
  { icon: Layers, label: "Antrean pintar", detail: "Acak cerdas, ulangi, dan rekomendasi serupa" },
  { icon: HardDrive, label: "Offline & FLAC", detail: "Berkas lokal dan unduhan menyatu di pustaka" },
  { icon: Flame, label: "Api beruntun", detail: "Progres dengar harian, dari Lilin sampai Galaksi" },
  { icon: RefreshCw, label: "Cadangan .euristic", detail: "Terkompresi rapat; JSON lama tetap terbaca" },
  { icon: Car, label: "Android Auto", detail: "Kendali pemutaran langsung dari layar mobil" },
  { icon: Globe, label: "3 bahasa", detail: "Indonesia, Inggris, dan Mandarin sederhana" },
  { icon: Music2, label: "Video musik", detail: "Coming Soon · audio berjalan normal" },
];

const FAQS: FaqItem[] = [
  {
    q: "Bagaimana cara memasangnya?",
    a: "Unduh APK sesuai arsitektur perangkat, buka berkasnya, lalu izinkan pemasangan dari browser atau pengelola berkas.",
  },
  {
    q: "Apakah APK ini aman?",
    a: "Ditandatangani kunci rilis resmi Euristic. Hash SHA-256 dicantumkan dan diperiksa otomatis sebelum pembaruan dipasang.",
  },
  {
    q: "Bagaimana cara update ke versi baru?",
    a: "Aplikasi mengecek manifest resmi sendiri dan menawarkan pembaruan langsung dari dalam Euristic.",
  },
  {
    q: "Kenapa ukuran APK-nya kecil?",
    a: "Build rilis memakai R8, minify, dan pemisahan per arsitektur (ABI split). Versi arm64 sekitar 19 MB.",
  },
  {
    q: "Perlu membuat akun?",
    a: "Tidak wajib untuk mencari dan memutar lagu. Masuk hanya diperlukan untuk sinkronisasi playlist pribadi.",
  },
];

const HERO_SCREENS = [
  { id: "cari", label: "Cari", image: IMG_CARI, alt: "Layar Cari Euristic" },
  { id: "beranda", label: "Beranda", image: IMG_BERANDA, alt: "Layar Beranda Euristic" },
  { id: "lirik", label: "Lirik", image: IMG_LIRIK, alt: "Layar Lirik Euristic" },
] as const;

function useScrollProgress() {
  const [progress, setProgress] = useState(0);
  const [scrolled, setScrolled] = useState(false);

  useEffect(() => {
    const onScroll = () => {
      const top = window.scrollY;
      const max = document.documentElement.scrollHeight - window.innerHeight;
      setScrolled(top > 24);
      setProgress(max > 0 ? Math.min(1, Math.max(0, top / max)) : 0);
    };
    onScroll();
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  }, []);

  return { progress, scrolled };
}

function useReveal<T extends HTMLElement>() {
  const ref = useRef<T | null>(null);
  const [visible, setVisible] = useState(false);

  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      setVisible(true);
      return;
    }
    const io = new IntersectionObserver(
      (entries) => {
        if (entries[0]?.isIntersecting) {
          setVisible(true);
          io.disconnect();
        }
      },
      { threshold: 0.14 }
    );
    io.observe(el);
    return () => io.disconnect();
  }, []);

  return { ref, visible };
}

function SpotlightCard({
  children,
  className = "",
}: {
  children: React.ReactNode;
  className?: string;
}) {
  const cardRef = useRef<HTMLDivElement | null>(null);

  const handleMove = (e: React.MouseEvent<HTMLDivElement>) => {
    const el = cardRef.current;
    if (!el) return;
    const rect = el.getBoundingClientRect();
    el.style.setProperty("--mx", `${e.clientX - rect.left}px`);
    el.style.setProperty("--my", `${e.clientY - rect.top}px`);
  };

  return (
    <div
      ref={cardRef}
      onMouseMove={handleMove}
      className={`spotlight-card ${className}`}
    >
      {children}
    </div>
  );
}

function RevealBlock({
  children,
  delay = 0,
  className = "",
}: {
  children: React.ReactNode;
  delay?: number;
  className?: string;
}) {
  const { ref, visible } = useReveal<HTMLDivElement>();
  return (
    <div
      ref={ref}
      style={{ transitionDelay: `${delay}ms` }}
      className={`reveal-block ${visible ? "is-visible" : ""} ${className}`}
    >
      {children}
    </div>
  );
}

export default function App() {
  const { progress, scrolled } = useScrollProgress();
  const [menuOpen, setMenuOpen] = useState(false);
  const [activeHeroIdx, setActiveHeroIdx] = useState(1);
  // Posisi kontinu carousel hero (pecahan saat digeser) supaya kartu
  // mengikuti jari/mouse 1:1, lalu snap ke indeks terdekat saat dilepas.
  const [heroPos, setHeroPos] = useState(1);
  const [heroDragging, setHeroDragging] = useState(false);
  const heroDragRef = useRef<{
    pointerId: number;
    startX: number;
    startY: number;
    startPos: number;
    lastX: number;
    lastT: number;
    velocity: number;
    moved: boolean;
    locked: boolean;
  } | null>(null);
  const heroSuppressClickRef = useRef(false);
  const [activeFeatureIdx, setActiveFeatureIdx] = useState(0);
  const [openFaq, setOpenFaq] = useState<number | null>(0);
  const [showAllAbis, setShowAllAbis] = useState(false);
  const [copiedSha, setCopiedSha] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);

  const [manifest, setManifest] = useState<ReleaseManifest | null>(null);
  const [isLiveManifest, setIsLiveManifest] = useState<boolean>(false);
  const [loadingManifest, setLoadingManifest] = useState<boolean>(true);
  const [abiInfo, setAbiInfo] = useState<AbiDetection | null>(null);

  const toastTimer = useRef<number | null>(null);
  const tiltRef = useRef<HTMLDivElement | null>(null);

  const showToast = (msg: string) => {
    setToast(msg);
    if (toastTimer.current) window.clearTimeout(toastTimer.current);
    toastTimer.current = window.setTimeout(() => setToast(null), 2400);
  };

  useEffect(() => {
    return () => {
      if (toastTimer.current) window.clearTimeout(toastTimer.current);
    };
  }, []);

  useEffect(() => {
    let cancelled = false;

    async function load() {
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
        // fallback ke sinyal lain
      }

      // Sinyal nyata tambahan: Brave menyembunyikan architecture/bitness,
      // jadi GPU WebGL + layar sentuh menentukan keluarga SoC.
      let webglRenderer = "";
      try {
        const canvas = document.createElement("canvas");
        const gl = (canvas.getContext("webgl") ||
          canvas.getContext(
            "experimental-webgl",
          )) as WebGLRenderingContext | null;
        const ext = gl?.getExtension("WEBGL_debug_renderer_info");
        if (gl && ext) {
          webglRenderer = String(
            gl.getParameter(ext.UNMASKED_RENDERER_WEBGL) ?? "",
          );
        }
      } catch {
        // abaikan, sinyal lain masih ada
      }

      if (!cancelled) {
        setAbiInfo(
          detectAbi(hints, navigator.userAgent, {
            webglRenderer,
            maxTouchPoints: navigator.maxTouchPoints ?? 0,
          }),
        );
      }

      try {
        const res = await fetch("/euristic/latest.json", { cache: "no-store" });
        if (!res.ok) throw new Error("manifest_unavailable");
        const data = (await res.json()) as ReleaseManifest;
        if (!cancelled && data?.versionName) {
          setManifest(data);
          setIsLiveManifest(true);
        } else {
          throw new Error("invalid_manifest");
        }
      } catch {
        if (!cancelled) {
          setManifest(PREVIEW_MANIFEST);
          setIsLiveManifest(false);
        }
      } finally {
        if (!cancelled) setLoadingManifest(false);
      }
    }

    load();
    return () => {
      cancelled = true;
    };
  }, []);

  const currentManifest = manifest ?? PREVIEW_MANIFEST;
  // Hanya APK yang beneran cocok yang ditampilkan. Device tidak
  // didukung / arsitektur tak pasti / APK ABI itu tidak ada di manifest
  // -> fallback maaf + unduh manual, tanpa tebakan.
  const matchedAsset =
    abiInfo?.supported && abiInfo.abi
      ? currentManifest.assets[abiInfo.abi]
      : undefined;
  const assetMissing = Boolean(
    abiInfo?.supported && abiInfo.abi && isLiveManifest && !matchedAsset,
  );
  const deviceSupported = Boolean(matchedAsset) && !assetMissing;
  const recommendedAsset = deviceSupported ? matchedAsset : undefined;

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

  const handleHeroTilt = (e: React.MouseEvent<HTMLDivElement>) => {
    const el = tiltRef.current;
    if (!el || heroDragging || window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    const rect = el.getBoundingClientRect();
    const x = (e.clientX - rect.left) / rect.width - 0.5;
    const y = (e.clientY - rect.top) / rect.height - 0.5;
    el.style.setProperty("--rx", `${(-y * 7).toFixed(2)}deg`);
    el.style.setProperty("--ry", `${(x * 9).toFixed(2)}deg`);
  };

  const resetHeroTilt = () => {
    const el = tiltRef.current;
    if (!el) return;
    el.style.setProperty("--rx", "0deg");
    el.style.setProperty("--ry", "0deg");
  };

  // Geser carousel hero: 1:1 mengikuti jari/mouse (92px = 1 kartu, sama
  // dengan jarak antar kartu), rubber-band di ujung, snap spring saat lepas.
  const HERO_STEP_PX = 92;
  const goHero = (idx: number) => {
    const clamped = Math.min(HERO_SCREENS.length - 1, Math.max(0, idx));
    setActiveHeroIdx(clamped);
    setHeroPos(clamped);
  };

  const onHeroPointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (e.pointerType === "mouse" && e.button !== 0) return;
    heroDragRef.current = {
      pointerId: e.pointerId,
      startX: e.clientX,
      startY: e.clientY,
      startPos: heroPos,
      lastX: e.clientX,
      lastT: performance.now(),
      velocity: 0,
      moved: false,
      locked: false,
    };
  };

  const onHeroPointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    const drag = heroDragRef.current;
    if (!drag || drag.pointerId !== e.pointerId) return;
    const dx = e.clientX - drag.startX;
    const dy = e.clientY - drag.startY;
    if (!drag.locked) {
      if (Math.abs(dx) < 6 && Math.abs(dy) < 6) return;
      // Gerakan dominan vertikal = scroll halaman, jangan rebut.
      if (Math.abs(dy) > Math.abs(dx)) {
        heroDragRef.current = null;
        return;
      }
      drag.locked = true;
      drag.moved = true;
      setHeroDragging(true);
      resetHeroTilt();
      e.currentTarget.setPointerCapture(e.pointerId);
    }
    const now = performance.now();
    const dt = now - drag.lastT;
    if (dt > 0) drag.velocity = (e.clientX - drag.lastX) / dt;
    drag.lastX = e.clientX;
    drag.lastT = now;

    let pos = drag.startPos - dx / HERO_STEP_PX;
    const max = HERO_SCREENS.length - 1;
    if (pos < 0) pos = pos * 0.35;
    if (pos > max) pos = max + (pos - max) * 0.35;
    setHeroPos(pos);
    setActiveHeroIdx(Math.min(max, Math.max(0, Math.round(pos))));
  };

  const endHeroDrag = (e: React.PointerEvent<HTMLDivElement>) => {
    const drag = heroDragRef.current;
    if (!drag || drag.pointerId !== e.pointerId) return;
    heroDragRef.current = null;
    if (!drag.moved) return;
    heroSuppressClickRef.current = true;
    setHeroDragging(false);
    let target = Math.round(heroPos);
    if (Math.abs(drag.velocity) > 0.35) {
      target = drag.velocity < 0 ? Math.ceil(heroPos) : Math.floor(heroPos);
      if (target === Math.round(drag.startPos)) {
        target += drag.velocity < 0 ? 1 : -1;
      }
    }
    goHero(target);
  };

  const scrollTo = (id: string) => {
    setMenuOpen(false);
    const el = document.getElementById(id);
    if (el) el.scrollIntoView({ behavior: "smooth", block: "start" });
  };

  const activeFeature = FEATURES[activeFeatureIdx];

  return (
    <div className="min-h-screen bg-[#08080A] text-[#F4F4F5] selection:bg-[#F5B82E]/25 selection:text-[#F4F4F5] overflow-x-clip">
      <style>{`
        :root {
          --ease-spring: cubic-bezier(0.22, 1, 0.36, 1);
          --accent-gold: #F5B82E;
          --accent-red: #E53935;
        }

        html {
          font-family: system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif;
          background-color: #08080A;
          scroll-behavior: smooth;
          -webkit-font-smoothing: antialiased;
        }

        .progress-line {
          transform-origin: 0 50%;
          transition: transform 80ms linear;
        }

        .hero-enter {
          opacity: 0;
          transform: translateY(18px);
          animation: heroIn 720ms var(--ease-spring) forwards;
        }
        .hero-enter-d1 { animation-delay: 60ms; }
        .hero-enter-d2 { animation-delay: 140ms; }
        .hero-enter-d3 { animation-delay: 220ms; }
        .hero-enter-d4 { animation-delay: 300ms; }

        @keyframes heroIn {
          to { opacity: 1; transform: translateY(0); }
        }

        .reveal-block {
          opacity: 0;
          transform: translateY(20px);
          transition: opacity 640ms var(--ease-spring), transform 640ms var(--ease-spring);
        }
        .reveal-block.is-visible {
          opacity: 1;
          transform: translateY(0);
        }

        .spotlight-card {
          position: relative;
          background: #0F0F12;
          border: 1px solid rgba(255, 255, 255, 0.075);
          border-radius: 20px;
          overflow: hidden;
          transition: border-color 260ms var(--ease-spring), transform 260ms var(--ease-spring), background-color 260ms var(--ease-spring);
        }
        .spotlight-card::before {
          content: "";
          position: absolute;
          inset: 0;
          pointer-events: none;
          opacity: 0;
          background: radial-gradient(
            320px circle at var(--mx, 50%) var(--my, 50%),
            rgba(245, 184, 46, 0.11),
            rgba(229, 57, 53, 0.04) 40%,
            transparent 72%
          );
          transition: opacity 280ms var(--ease-spring);
        }
        .spotlight-card:hover {
          border-color: rgba(245, 184, 46, 0.28);
          transform: translateY(-2px);
          background: #121216;
        }
        .spotlight-card:hover::before {
          opacity: 1;
        }

        .phone-tilt-stage {
          transform: perspective(1200px) rotateX(var(--rx, 0deg)) rotateY(var(--ry, 0deg));
          transition: transform 320ms var(--ease-spring);
          will-change: transform;
        }

        .phone-deck-card {
          transition:
            transform 560ms var(--ease-spring),
            opacity 480ms var(--ease-spring),
            filter 480ms var(--ease-spring),
            box-shadow 560ms var(--ease-spring);
        }

        .feature-screen-swap {
          animation: screenSwap 460ms var(--ease-spring);
        }
        @keyframes screenSwap {
          from { opacity: 0; transform: translateY(14px) scale(0.975); }
          to { opacity: 1; transform: translateY(0) scale(1); }
        }

        .feature-copy-swap {
          animation: copySwap 420ms var(--ease-spring);
        }
        @keyframes copySwap {
          from { opacity: 0; transform: translateY(10px); }
          to { opacity: 1; transform: translateY(0); }
        }

        .accordion-panel {
          display: grid;
          grid-template-rows: 0fr;
          transition: grid-template-rows 360ms var(--ease-spring), opacity 300ms var(--ease-spring);
          opacity: 0;
        }
        .accordion-panel.is-open {
          grid-template-rows: 1fr;
          opacity: 1;
        }
        .accordion-inner {
          overflow: hidden;
        }

        .tab-indicator {
          transition: transform 380ms var(--ease-spring);
        }

        .mobile-drawer {
          display: grid;
          grid-template-rows: 0fr;
          opacity: 0;
          transition: grid-template-rows 320ms var(--ease-spring), opacity 240ms var(--ease-spring);
        }
        .mobile-drawer.is-open {
          grid-template-rows: 1fr;
          opacity: 1;
        }

        .toast-enter {
          animation: toastIn 280ms var(--ease-spring);
        }
        @keyframes toastIn {
          from { opacity: 0; transform: translate(-50%, 10px) scale(0.96); }
          to { opacity: 1; transform: translate(-50%, 0) scale(1); }
        }

        .grain-subtle {
          background-image: radial-gradient(rgba(255,255,255,0.035) 1px, transparent 0);
          background-size: 28px 28px;
          mask-image: radial-gradient(ellipse 68% 58% at 50% 0%, #000 35%, transparent 100%);
          -webkit-mask-image: radial-gradient(ellipse 68% 58% at 50% 0%, #000 35%, transparent 100%);
        }

        @media (prefers-reduced-motion: reduce) {
          html { scroll-behavior: auto; }
          .hero-enter, .reveal-block, .feature-screen-swap, .feature-copy-swap, .toast-enter {
            animation: none !important;
            transition: none !important;
            opacity: 1 !important;
            transform: none !important;
          }
          .phone-tilt-stage, .phone-deck-card, .tab-indicator, .accordion-panel {
            transition: none !important;
          }
        }
      `}</style>

      {/* Scroll Progress Hairline */}
      <div className="fixed top-0 inset-x-0 h-[2px] z-50 pointer-events-none bg-transparent">
        <div
          className="h-full progress-line bg-gradient-to-r from-[#E53935] via-[#F5B82E] to-[#F5B82E]"
          style={{ transform: `scaleX(${progress})` }}
        />
      </div>

      {/* Background Subtle Architectural Grid & Warm Ambient Horizon */}
      <div className="pointer-events-none fixed inset-0 -z-10 overflow-hidden">
        <div className="absolute -top-48 left-1/2 -translate-x-1/2 w-[900px] h-[460px] rounded-full bg-[radial-gradient(ellipse_at_center,rgba(229,57,53,0.10)_0%,rgba(245,184,46,0.06)_42%,transparent_72%)] blur-2xl" />
        <div className="absolute inset-0 grain-subtle opacity-60" />
      </div>

      {/* Sticky Navigation */}
      <header className="sticky top-0 z-40 px-3 sm:px-6 pt-3">
        <div
          className={`mx-auto max-w-[1120px] rounded-2xl border transition-all duration-300 ${
            scrolled || menuOpen
              ? "bg-[#0D0D10]/85 border-white/10 backdrop-blur-xl shadow-[0_12px_40px_rgba(0,0,0,0.45)]"
              : "bg-transparent border-transparent"
          }`}
        >
          <div className="flex items-center justify-between px-4 py-2.5">
            <button
              type="button"
              onClick={() => window.scrollTo({ top: 0, behavior: "smooth" })}
              className="flex items-center gap-2.5 group focus:outline-none focus-visible:ring-2 focus-visible:ring-[#F5B82E] rounded-xl pr-2"
            >
              <img draggable={false}
                src={IMG_LOGO}
                alt="Euristic"
                className="w-8 h-8 rounded-[10px] object-cover ring-1 ring-white/10 transition-transform duration-300 group-hover:scale-105"
              />
              <span className="text-[17px] font-semibold tracking-[-0.02em] text-[#F4F4F5]">
                Euristic
              </span>
            </button>

            <nav className="hidden md:flex items-center gap-1">
              {[
                { label: "Fitur", id: "fitur" },
                { label: "Kemampuan", id: "kemampuan" },
                { label: "Unduh", id: "unduh" },
                { label: "FAQ", id: "faq" },
              ].map((link) => (
                <button
                  key={link.id}
                  type="button"
                  onClick={() => scrollTo(link.id)}
                  className="px-3.5 py-1.5 text-[14px] text-[#A1A1AA] hover:text-[#F4F4F5] transition-colors rounded-lg hover:bg-white/[0.05]"
                >
                  {link.label}
                </button>
              ))}
            </nav>

            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => scrollTo("unduh")}
                className="hidden sm:inline-flex items-center gap-1.5 bg-[#F4F4F5] hover:bg-white text-[#08080A] font-semibold text-[13.5px] px-4 py-2 rounded-full transition-all duration-200 active:scale-[0.96]"
              >
                <Download className="w-3.5 h-3.5" />
                Unduh
              </button>
              <button
                type="button"
                aria-label="Toggle menu"
                onClick={() => setMenuOpen((o) => !o)}
                className="md:hidden inline-flex items-center justify-center w-9 h-9 rounded-xl border border-white/10 bg-white/[0.04] text-[#F4F4F5] active:scale-95 transition-transform"
              >
                {menuOpen ? <X className="w-4 h-4" /> : <Menu className="w-4 h-4" />}
              </button>
            </div>
          </div>

          {/* Mobile Drawer */}
          <div className={`mobile-drawer md:hidden ${menuOpen ? "is-open" : ""}`}>
            <div className="overflow-hidden">
              <div className="border-t border-white/[0.07] px-3 py-3 flex flex-col gap-1">
                {[
                  { label: "Fitur", id: "fitur" },
                  { label: "Kemampuan", id: "kemampuan" },
                  { label: "Unduh", id: "unduh" },
                  { label: "FAQ", id: "faq" },
                ].map((link) => (
                  <button
                    key={link.id}
                    type="button"
                    onClick={() => scrollTo(link.id)}
                    className="w-full text-left px-3 py-2.5 rounded-xl text-[15px] text-[#D4D4D8] hover:bg-white/[0.06] transition-colors"
                  >
                    {link.label}
                  </button>
                ))}
                <button
                  type="button"
                  onClick={() => scrollTo("unduh")}
                  className="mt-1.5 w-full inline-flex items-center justify-center gap-2 bg-[#F4F4F5] text-[#08080A] font-semibold text-[14.5px] px-4 py-2.5 rounded-xl active:scale-[0.98] transition-transform"
                >
                  <Download className="w-4 h-4" />
                  Unduh APK
                </button>
              </div>
            </div>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-[1120px] px-5 sm:px-6">
        {/* HERO */}
        <section className="pt-12 sm:pt-16 lg:pt-20 pb-14 lg:pb-24 grid lg:grid-cols-[1.06fr_0.94fr] gap-12 lg:gap-10 items-center">
          <div>
            <div className="hero-enter hero-enter-d1 inline-flex items-center gap-2 rounded-full border border-white/10 bg-white/[0.03] px-3 py-1 text-[12.5px] text-[#D4D4D8] mb-6">
              <span className="w-1.5 h-1.5 rounded-full bg-[#E53935]" />
              <span className="tabular-nums font-medium">
                {loadingManifest ? "Memuat versi…" : `v${currentManifest.versionName}`}
              </span>
              <span className="text-white/25">·</span>
              <span className="text-[#A1A1AA]">Android 8.0+</span>
              <span className="text-white/25">·</span>
              <span className="text-[#F5B82E] font-medium">Tanpa iklan</span>
            </div>

            <h1 className="hero-enter hero-enter-d2 text-[clamp(2.5rem,6vw,4.35rem)] font-bold leading-[1.02] tracking-[-0.04em] text-[#F4F4F5]">
              Musikmu, liriknya{" "}
              <span className="bg-gradient-to-r from-[#F5B82E] via-[#F7CE68] to-[#E53935] bg-clip-text text-transparent">
                ikut bernyanyi.
              </span>
            </h1>

            <p className="hero-enter hero-enter-d3 mt-5 text-[17px] sm:text-[18px] leading-[1.6] text-[#9B9BA3] max-w-[34ch]">
              YouTube Music, berkas lokal, dan offline dalam satu pustaka. Lirik menyala per kata, ringan ~19 MB.
            </p>

            <div className="hero-enter hero-enter-d4 mt-8 flex flex-wrap items-center gap-3">
              <button
                type="button"
                onClick={() => scrollTo("unduh")}
                className="inline-flex items-center gap-2 bg-[#F4F4F5] hover:bg-white text-[#08080A] font-semibold text-[15px] px-6 py-3.5 rounded-full transition-all duration-200 active:scale-[0.97] shadow-[0_8px_28px_rgba(244,244,245,0.12)]"
              >
                <Download className="w-4 h-4" />
                Unduh Android
              </button>
              <button
                type="button"
                onClick={() => scrollTo("fitur")}
                className="inline-flex items-center gap-1.5 bg-white/[0.05] hover:bg-white/[0.1] border border-white/10 text-[#F4F4F5] font-medium text-[15px] px-5 py-3.5 rounded-full transition-all duration-200 active:scale-[0.97]"
              >
                Lihat fitur
                <ArrowUpRight className="w-4 h-4 text-[#A1A1AA]" />
              </button>
            </div>

            <div className="hero-enter hero-enter-d4 mt-8 flex flex-wrap items-center gap-x-6 gap-y-2 text-[13.5px] text-[#8E8E98] tabular-nums">
              <span>
                Ukuran{" "}
                <strong className="text-[#E4E4E7] font-medium">
                  {recommendedAsset ? fmtMB(recommendedAsset.size) : "—"}
                </strong>
              </span>
              <span>
                Arsitektur{" "}
                <strong className="text-[#E4E4E7] font-medium">
                  {!abiInfo
                    ? "mendeteksi…"
                    : deviceSupported
                      ? abiInfo.abi
                      : "tidak didukung"}
                </strong>
              </span>
              <span>
                Paket <code className="text-[#C4C4CC] text-[12.5px]">com.app.euristic</code>
              </span>
            </div>
          </div>

          {/* Interactive 3-Phone Deck */}
          <div
            className="hero-enter hero-enter-d3 flex flex-col items-center"
            onMouseMove={handleHeroTilt}
            onMouseLeave={resetHeroTilt}
          >
            <div
              ref={tiltRef}
              role="group"
              aria-label="Geser untuk melihat layar Cari, Beranda, dan Lirik"
              data-hero-pos={heroPos.toFixed(3)}
              data-hero-active={activeHeroIdx}
              onPointerDown={onHeroPointerDown}
              onPointerMove={onHeroPointerMove}
              onPointerUp={endHeroDrag}
              onPointerCancel={endHeroDrag}
              className={`phone-tilt-stage relative w-full max-w-[440px] h-[430px] sm:h-[490px] flex items-center justify-center touch-pan-y select-none ${
                heroDragging ? "cursor-grabbing" : "cursor-grab"
              }`}
            >
              {HERO_SCREENS.map((screen, idx) => {
                const offset = idx - heroPos;
                const abs = Math.min(Math.abs(offset), 1);
                const isActive = idx === activeHeroIdx;
                const translateX = offset * HERO_STEP_PX;
                const translateY = Math.abs(offset) * 18;
                const rotate = offset * 6.5;
                const scale = 1 - abs * 0.16;
                const zIndex = 30 - Math.round(Math.abs(offset) * 10);

                return (
                  <button
                    key={screen.id}
                    type="button"
                    aria-label={`Tampilkan layar ${screen.label}`}
                    onClick={() => {
                      if (heroSuppressClickRef.current) {
                        heroSuppressClickRef.current = false;
                        return;
                      }
                      goHero(idx);
                    }}
                    style={{
                      transform: `translate3d(${translateX}px, ${translateY}px, 0) rotate(${rotate}deg) scale(${scale})`,
                      zIndex,
                      opacity: 1 - abs * 0.44,
                      transition: heroDragging ? "none" : undefined,
                    }}
                    className={`phone-deck-card absolute w-[195px] sm:w-[228px] rounded-[32px] overflow-hidden border focus:outline-none focus-visible:ring-2 focus-visible:ring-[#F5B82E] ${
                      isActive
                        ? "border-white/20 shadow-[0_36px_80px_rgba(0,0,0,0.75)] ring-1 ring-[#F5B82E]/20"
                        : "border-white/10 shadow-[0_20px_50px_rgba(0,0,0,0.55)]"
                    }`}
                  >
                    <img
                      src={screen.image}
                      alt={screen.alt}
                      className="w-full h-auto block select-none"
                      draggable={false}
                    />
                  </button>
                );
              })}
            </div>

            {/* Screen Switcher Pills */}
            <div className="mt-4 inline-flex items-center gap-1 p-1 rounded-full border border-white/[0.08] bg-[#101014]">
              {HERO_SCREENS.map((screen, idx) => {
                const active = idx === activeHeroIdx;
                return (
                  <button
                    key={screen.id}
                    type="button"
                    onClick={() => goHero(idx)}
                    className={`px-3.5 py-1.5 rounded-full text-[13px] font-medium transition-all duration-200 ${
                      active
                        ? "bg-white/[0.12] text-[#F4F4F5] shadow-sm"
                        : "text-[#8E8E98] hover:text-[#D4D4D8]"
                    }`}
                  >
                    {screen.label}
                  </button>
                );
              })}
            </div>
          </div>
        </section>

        {/* FITUR INTERAKTIF */}
        <section id="fitur" className="scroll-mt-24 py-16 lg:py-24 border-t border-white/[0.07]">
          <RevealBlock>
            <div className="flex flex-col md:flex-row md:items-end justify-between gap-6 mb-12">
              <div>
                <p className="text-[12.5px] font-semibold uppercase tracking-[0.14em] text-[#F5B82E] mb-2">
                  Fitur utama
                </p>
                <h2 className="text-[clamp(1.85rem,4vw,2.75rem)] font-bold tracking-[-0.03em] leading-[1.08]">
                  Dirancang terasa hidup.
                </h2>
              </div>

              {/* Sliding Segmented Control */}
              <div className="relative inline-grid grid-cols-3 p-1 rounded-2xl border border-white/[0.08] bg-[#101013] w-full sm:w-auto sm:min-w-[360px]">
                <div
                  className="tab-indicator absolute top-1 bottom-1 left-1 rounded-xl bg-white/[0.11] border border-white/10"
                  style={{
                    width: "calc((100% - 8px) / 3)",
                    transform: `translateX(${activeFeatureIdx * 100}%)`,
                  }}
                />
                {FEATURES.map((f, idx) => (
                  <button
                    key={f.id}
                    type="button"
                    onClick={() => setActiveFeatureIdx(idx)}
                    className={`relative z-10 px-3 py-2 text-[13px] sm:text-[13.5px] font-medium rounded-xl transition-colors whitespace-nowrap ${
                      idx === activeFeatureIdx
                        ? "text-[#F4F4F5]"
                        : "text-[#8E8E98] hover:text-[#D4D4D8]"
                    }`}
                  >
                    {f.tab}
                  </button>
                ))}
              </div>
            </div>
          </RevealBlock>

          <RevealBlock delay={80}>
            <div className="rounded-[28px] border border-white/[0.08] bg-[#0D0D10] p-6 sm:p-10 lg:p-12 grid lg:grid-cols-[1.05fr_0.95fr] gap-10 items-center">
              <div key={`copy-${activeFeature.id}`} className="feature-copy-swap">
                <div className="inline-flex items-center gap-2 text-[13px] font-mono text-[#F5B82E] mb-4">
                  <span>{activeFeature.num}</span>
                  <span className="w-6 h-px bg-[#F5B82E]/50" />
                  <span className="text-[#9B9BA3] font-sans">{activeFeature.tab}</span>
                </div>
                <h3 className="text-[clamp(1.6rem,3.2vw,2.25rem)] font-bold tracking-[-0.025em] leading-[1.12] text-[#F4F4F5]">
                  {activeFeature.title}
                </h3>
                <p className="mt-4 text-[16px] leading-[1.65] text-[#9B9BA3] max-w-[42ch]">
                  {activeFeature.desc}
                </p>

                <div className="mt-7 flex flex-wrap gap-2">
                  {activeFeature.points.map((pt) => (
                    <span
                      key={pt}
                      className="inline-flex items-center gap-1.5 rounded-full border border-white/[0.09] bg-white/[0.03] px-3.5 py-1.5 text-[13px] text-[#D4D4D8]"
                    >
                      <span className="w-1.5 h-1.5 rounded-full bg-[#F5B82E]" />
                      {pt}
                    </span>
                  ))}
                </div>
              </div>

              <div className="flex justify-center">
                <div
                  key={`img-${activeFeature.id}`}
                  className="feature-screen-swap w-[225px] sm:w-[255px] rounded-[34px] border border-white/15 overflow-hidden shadow-[0_30px_70px_rgba(0,0,0,0.65)] ring-1 ring-white/5"
                >
                  <img draggable={false}
                    src={activeFeature.image}
                    alt={activeFeature.alt}
                    className="w-full h-auto block"
                  />
                </div>
              </div>
            </div>
          </RevealBlock>
        </section>

        {/* BENTO CAPABILITIES */}
        <section id="kemampuan" className="scroll-mt-24 py-16 lg:py-24 border-t border-white/[0.07]">
          <RevealBlock>
            <div className="mb-10">
              <p className="text-[12.5px] font-semibold uppercase tracking-[0.14em] text-[#E53935] mb-2">
                Kemampuan
              </p>
              <h2 className="text-[clamp(1.85rem,4vw,2.65rem)] font-bold tracking-[-0.03em] leading-[1.08]">
                Lengkap tanpa terasa berat.
              </h2>
            </div>
          </RevealBlock>

          <div className="grid sm:grid-cols-2 lg:grid-cols-3 gap-4">
            {CAPABILITIES.map((item, idx) => {
              const Icon = item.icon;
              return (
                <RevealBlock key={item.title} delay={idx * 45}>
                  <SpotlightCard className="p-6 h-full flex flex-col">
                    <div className="w-10 h-10 rounded-xl bg-white/[0.04] border border-white/[0.08] flex items-center justify-center text-[#F5B82E] mb-5">
                      <Icon className="w-5 h-5" />
                    </div>
                    <h3 className="text-[17px] font-semibold tracking-[-0.015em] text-[#F4F4F5]">
                      {item.title}
                    </h3>
                    <p className="mt-2 text-[14.5px] leading-[1.6] text-[#9B9BA3]">
                      {item.desc}
                    </p>
                  </SpotlightCard>
                </RevealBlock>
              );
            })}
          </div>

          {/* Hairline Extra Strip */}
          <RevealBlock delay={100}>
            <div className="mt-10 rounded-[24px] border border-white/[0.07] bg-[#0B0B0E] px-5 sm:px-7 py-2 grid sm:grid-cols-2 gap-x-10">
              {EXTRAS.map((extra) => {
                const Icon = extra.icon;
                return (
                  <div
                    key={extra.label}
                    className="flex items-start gap-3.5 py-4 border-b border-white/[0.06] last:border-b-0 sm:[&:nth-last-child(2)]:border-b-0"
                  >
                    <Icon className="w-4 h-4 text-[#8E8E98] mt-1 shrink-0" />
                    <div>
                      <div className="text-[14.5px] font-medium text-[#E4E4E7]">
                        {extra.label}
                      </div>
                      <div className="text-[13.5px] text-[#8E8E98] mt-0.5">
                        {extra.detail}
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          </RevealBlock>
        </section>

        {/* DOWNLOAD CENTER */}
        <section id="unduh" className="scroll-mt-24 py-16 lg:py-24 border-t border-white/[0.07]">
          <RevealBlock>
            <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4 mb-10">
              <div>
                <p className="text-[12.5px] font-semibold uppercase tracking-[0.14em] text-[#F5B82E] mb-2">
                  Unduh
                </p>
                <h2 className="text-[clamp(1.85rem,4vw,2.65rem)] font-bold tracking-[-0.03em] leading-[1.08]">
                  Rilis resmi terbaru.
                </h2>
              </div>

              <div className="inline-flex items-center gap-2 text-[13px] px-3 py-1.5 rounded-full border border-white/[0.08] bg-[#101013] text-[#A1A1AA] self-start sm:self-auto">
                <span
                  className={`w-2 h-2 rounded-full ${
                    isLiveManifest ? "bg-[#2ECC5E]" : "bg-[#F5B82E]"
                  }`}
                />
                {isLiveManifest
                  ? `Manifest live · ${publishedDate}`
                  : "Manifest belum terjangkau — coba muat ulang"}
              </div>
            </div>
          </RevealBlock>

          <RevealBlock delay={70}>
            <div className="rounded-[28px] border border-white/[0.08] bg-[#0D0D10] overflow-hidden">
              {/* Top Meta Strip */}
              <div className="px-6 sm:px-8 py-5 border-b border-white/[0.07] grid grid-cols-2 sm:grid-cols-4 gap-4 text-[13.5px]">
                <div>
                  <div className="text-[#7E7E88] text-[12px] uppercase tracking-wider">Versi</div>
                  <div className="mt-1 font-semibold text-[#F4F4F5] tabular-nums">
                    v{currentManifest.versionName}
                  </div>
                </div>
                <div>
                  <div className="text-[#7E7E88] text-[12px] uppercase tracking-wider">Kode</div>
                  <div className="mt-1 font-medium text-[#E4E4E7] tabular-nums">
                    {currentManifest.versionCode}
                  </div>
                </div>
                <div>
                  <div className="text-[#7E7E88] text-[12px] uppercase tracking-wider">Syarat</div>
                  <div className="mt-1 font-medium text-[#E4E4E7]">Android 8.0+</div>
                </div>
                <div>
                  <div className="text-[#7E7E88] text-[12px] uppercase tracking-wider">Paket</div>
                  <div className="mt-1 font-mono text-[12.5px] text-[#D4D4D8] truncate">
                    com.app.euristic
                  </div>
                </div>
              </div>

              {/* Recommended Asset Card */}
              <div className="p-6 sm:p-8">
                {recommendedAsset && abiInfo?.abi && (
                  <div className="rounded-2xl border border-[#F5B82E]/25 bg-gradient-to-br from-[#F5B82E]/[0.06] via-[#121215] to-[#E53935]/[0.04] p-5 sm:p-6 flex flex-col sm:flex-row sm:items-center justify-between gap-5">
                    <div className="min-w-0">
                      <div className="flex flex-wrap items-center gap-2 mb-2">
                        <span className="inline-flex items-center gap-1 text-[11.5px] font-semibold uppercase tracking-wider px-2.5 py-0.5 rounded-full bg-[#F5B82E]/15 text-[#F5B82E]">
                          <ShieldCheck className="w-3.5 h-3.5" />
                          {abiInfo.confidence === "pasti"
                            ? "Cocok untuk perangkat ini"
                            : "Perkiraan cocok untuk perangkat ini"}
                        </span>
                        <span className="text-[12.5px] font-mono text-[#D4D4D8]">
                          {abiInfo.abi}
                        </span>
                        <span className="text-[12.5px] text-[#8E8E98] tabular-nums">
                          {fmtMB(recommendedAsset.size)}
                        </span>
                      </div>
                      <div className="text-[16px] sm:text-[17px] font-semibold text-[#F4F4F5] break-all">
                        {recommendedAsset.fileName}
                      </div>
                      <div className="mt-2 flex items-center gap-2">
                        <code className="text-[11.5px] text-[#8E8E98] font-mono truncate max-w-[340px]">
                          SHA-256: {recommendedAsset.sha256}
                        </code>
                        <button
                          type="button"
                          onClick={() => handleCopySha(abiInfo.abi!, recommendedAsset.sha256)}
                          className="shrink-0 inline-flex items-center gap-1 text-[12px] text-[#D4D4D8] hover:text-[#F5B82E] transition-colors"
                          aria-label="Salin SHA-256"
                        >
                          {copiedSha === abiInfo.abi ? (
                            <Check className="w-3.5 h-3.5 text-[#2ECC5E]" />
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
                      className="shrink-0 inline-flex items-center justify-center gap-2 bg-[#F4F4F5] hover:bg-white text-[#08080A] font-semibold text-[14.5px] px-6 py-3.5 rounded-full transition-all duration-200 active:scale-[0.97]"
                    >
                      <Download className="w-4 h-4" />
                      Unduh APK
                    </a>
                  </div>
                )}

                {abiInfo && !deviceSupported && (
                  <div
                    role="status"
                    className="rounded-2xl border border-white/[0.1] bg-[#121215] p-5 sm:p-6"
                  >
                    <div className="text-[17px] sm:text-[18px] font-semibold text-[#F4F4F5]">
                      Maaf, Euristic belum bisa di device anda
                    </div>
                  </div>
                )}

                <p className="mt-4 text-[13px] text-[#8E8E98]">
                  {abiInfo ? abiInfo.summary : "Mendeteksi perangkat…"}
                  {abiInfo?.supported ? ` · ${abiInfo.note}` : ""}
                </p>

                {/* Other ABIs Toggle */}
                <div className="mt-6 pt-5 border-t border-white/[0.06]">
                  <button
                    type="button"
                    onClick={() => setShowAllAbis((v) => !v)}
                    className="inline-flex items-center gap-2 text-[14px] font-medium text-[#D4D4D8] hover:text-[#F4F4F5] transition-colors"
                  >
                    Perangkat lain
                    <ChevronDown
                      className={`w-4 h-4 text-[#8E8E98] transition-transform duration-300 ${
                        showAllAbis ? "rotate-180" : ""
                      }`}
                    />
                  </button>

                  <div className={`accordion-panel ${showAllAbis ? "is-open" : ""}`}>
                    <div className="accordion-inner">
                      <div className="mt-4 divide-y divide-white/[0.06] rounded-2xl border border-white/[0.07] bg-[#0A0A0D]">
                        {ABI_ORDER.filter(
                          (abi) => !deviceSupported || abi !== abiInfo?.abi,
                        ).map((abi) => {
                          const asset = currentManifest.assets[abi];
                          if (!asset) return null;
                          return (
                            <div
                              key={abi}
                              className="px-4 sm:px-5 py-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3"
                            >
                              <div className="min-w-0">
                                <div className="flex items-center gap-2.5">
                                  <span className="text-[14.5px] font-medium text-[#F4F4F5]">
                                    {asset.fileName}
                                  </span>
                                  <span className="text-[12px] font-mono text-[#8E8E98]">
                                    {abi}
                                  </span>
                                </div>
                                <div className="mt-1 flex items-center gap-2 text-[12px] text-[#7E7E88] font-mono">
                                  <span className="truncate max-w-[280px]">{asset.sha256}</span>
                                  <button
                                    type="button"
                                    onClick={() => handleCopySha(abi, asset.sha256)}
                                    className="hover:text-[#F5B82E] transition-colors"
                                    aria-label={`Salin SHA-256 ${abi}`}
                                  >
                                    {copiedSha === abi ? (
                                      <Check className="w-3.5 h-3.5 text-[#2ECC5E]" />
                                    ) : (
                                      <Copy className="w-3.5 h-3.5" />
                                    )}
                                  </button>
                                </div>
                              </div>

                              <div className="flex items-center gap-4 shrink-0">
                                <span className="text-[13.5px] text-[#9B9BA3] tabular-nums">
                                  {fmtMB(asset.size)}
                                </span>
                                <a
                                  href={asset.url}
                                  target={isLiveManifest ? undefined : "_blank"}
                                  rel={isLiveManifest ? undefined : "noopener noreferrer"}
                                  className="inline-flex items-center gap-1 text-[13.5px] font-semibold text-[#F5B82E] hover:text-[#FFD166] transition-colors"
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
          </RevealBlock>
        </section>

        {/* FAQ */}
        <section id="faq" className="scroll-mt-24 py-16 lg:py-24 border-t border-white/[0.07]">
          <RevealBlock>
            <div className="grid lg:grid-cols-[0.8fr_1.2fr] gap-10 items-start">
              <div>
                <p className="text-[12.5px] font-semibold uppercase tracking-[0.14em] text-[#8E8E98] mb-2">
                  FAQ
                </p>
                <h2 className="text-[clamp(1.85rem,3.6vw,2.45rem)] font-bold tracking-[-0.03em] leading-[1.1]">
                  Pertanyaan umum.
                </h2>
              </div>

              <div className="divide-y divide-white/[0.08] border-y border-white/[0.08]">
                {FAQS.map((item, idx) => {
                  const isOpen = openFaq === idx;
                  return (
                    <div key={item.q}>
                      <button
                        type="button"
                        onClick={() => setOpenFaq(isOpen ? null : idx)}
                        className="w-full py-5 flex items-center justify-between gap-4 text-left group focus:outline-none focus-visible:ring-2 focus-visible:ring-[#F5B82E] rounded-lg"
                      >
                        <span className="text-[16px] font-medium text-[#E4E4E7] group-hover:text-white transition-colors">
                          {item.q}
                        </span>
                        <Plus
                          className={`w-4 h-4 text-[#8E8E98] shrink-0 transition-transform duration-300 ${
                            isOpen ? "rotate-45 text-[#F5B82E]" : ""
                          }`}
                        />
                      </button>
                      <div className={`accordion-panel ${isOpen ? "is-open" : ""}`}>
                        <div className="accordion-inner">
                          <p className="pb-5 text-[15px] leading-[1.65] text-[#9B9BA3] max-w-[52ch]">
                            {item.a}
                          </p>
                        </div>
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>
          </RevealBlock>
        </section>

        {/* SUPPORT STRIP */}
        <section className="py-8 pb-20">
          <RevealBlock>
            <div className="rounded-[28px] border border-white/[0.08] bg-gradient-to-r from-[#111115] via-[#0F0F12] to-[#141010] p-7 sm:p-10 flex flex-col sm:flex-row sm:items-center justify-between gap-6">
              <div>
                <h2 className="text-[22px] sm:text-[26px] font-bold tracking-[-0.025em] text-[#F4F4F5]">
                  Dukung Euristic
                </h2>
                <p className="mt-1.5 text-[15px] text-[#9B9BA3] max-w-[44ch]">
                  Gratis tanpa iklan oleh Xbibz Official Technology ID.
                </p>
              </div>
              <a
                href="https://sociabuzz.com/xbibzofficial"
                target="_blank"
                rel="noopener noreferrer"
                className="shrink-0 inline-flex items-center justify-center gap-2 bg-[#F5B82E] hover:bg-[#FFC947] text-[#08080A] font-semibold text-[14.5px] px-6 py-3 rounded-full transition-all duration-200 active:scale-[0.97]"
              >
                <Heart className="w-4 h-4" />
                Sociabuzz
              </a>
            </div>
          </RevealBlock>
        </section>
      </main>

      {/* FOOTER */}
      <footer className="border-t border-white/[0.07] py-10">
        <div className="mx-auto max-w-[1120px] px-5 sm:px-6 flex flex-col sm:flex-row sm:items-center justify-between gap-4 text-[13.5px] text-[#8E8E98]">
          <div className="flex items-center gap-2.5">
            <img draggable={false} src={IMG_LOGO} alt="Euristic" className="w-6 h-6 rounded-[7px]" />
            <span>
              <strong className="text-[#E4E4E7] font-medium">Euristic</strong> · Xbibz Official Technology ID
            </span>
          </div>
          <div className="flex flex-wrap items-center gap-x-6 gap-y-2">
            <a
              href="https://github.com/XbibzOfficial777"
              target="_blank"
              rel="noopener noreferrer"
              className="hover:text-[#F4F4F5] transition-colors"
            >
              GitHub
            </a>
            <a
              href="https://sociabuzz.com/xbibzofficial"
              target="_blank"
              rel="noopener noreferrer"
              className="hover:text-[#F4F4F5] transition-colors"
            >
              Sociabuzz
            </a>
            <a href="/euristic/latest.json" className="hover:text-[#F4F4F5] transition-colors">
              Manifest
            </a>
            <a href="/health" className="hover:text-[#F4F4F5] transition-colors">
              Status
            </a>
          </div>
        </div>
      </footer>

      {/* Toast Notification */}
      {toast && (
        <div
          role="status"
          className="toast-enter fixed bottom-6 left-1/2 -translate-x-1/2 z-50 inline-flex items-center gap-2 rounded-full border border-white/15 bg-[#141418]/95 backdrop-blur-xl px-4 py-2.5 text-[13.5px] font-medium text-[#F4F4F5] shadow-[0_16px_40px_rgba(0,0,0,0.6)]"
        >
          <Check className="w-4 h-4 text-[#2ECC5E]" />
          {toast}
        </div>
      )}
    </div>
  );
}
