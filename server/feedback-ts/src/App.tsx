import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  AlertTriangle,
  ArrowLeft,
  Check,
  CheckCheck,
  CheckSquare,
  CornerUpLeft,
  Eye,
  EyeOff,
  Lightbulb,
  LogOut,
  MessageSquare,
  Moon,
  RefreshCw,
  Search,
  Send,
  Smartphone,
  Sun,
  Trash2,
  User,
  X,
} from "lucide-react";

/* ---------------- Types (sesuai src/logic.js & FeedbackInbox DO) ---------------- */

export type FeedbackType = "feature" | "feedback" | "issue";
export type FeedbackStatus = "open" | "replied" | "closed";
export type FilterKey = "all" | FeedbackStatus | FeedbackType;

export interface ReplyQuote {
  from: "user" | "dev";
  body: string;
  at: number;
}

export interface FeedbackMessage {
  from: "user" | "dev";
  body: string;
  at: number;
  replyTo?: ReplyQuote | null;
}

export interface FeedbackThread {
  id: string;
  ticketNo?: number | null;
  type: FeedbackType;
  status: FeedbackStatus;
  title: string;
  contact?: string;
  appVersion?: string;
  device?: string;
  createdAt: number;
  updatedAt: number;
  messages: FeedbackMessage[];
}

/* ---------------- Constants & Demo Seed ---------------- */

const TYPE_LABEL: Record<FeedbackType, string> = {
  feature: "Request Fitur",
  feedback: "Feedback",
  issue: "Issue",
};

const STATUS_LABEL: Record<FeedbackStatus, string> = {
  open: "Terbuka",
  replied: "Dibalas",
  closed: "Ditutup",
};

const STATUS_LIST: FeedbackStatus[] = ["open", "replied", "closed"];

function createDemoThreads(): FeedbackThread[] {
  const now = Date.now();
  const min = 60_000;
  const hour = 60 * min;
  const day = 24 * hour;
  return [
    {
      id: "demo_1004",
      ticketNo: 1004,
      type: "feature",
      status: "open",
      title: "Dukungan sleep timer dengan fade-out",
      contact: "@raka_putra",
      appVersion: "1.1.4",
      device: "Redmi Note 13 4G · Android 14",
      createdAt: now - 3 * hour,
      updatedAt: now - 14 * min,
      messages: [
        {
          from: "user",
          body: "Halo min, bisa ditambahin sleep timer yang volumenya pelan-pelan mengecil (fade-out) 10 detik terakhir? Enak banget buat pengantar tidur.",
          at: now - 3 * hour,
        },
        {
          from: "user",
          body: "Kalau bisa juga ada pilihan 'Berhenti setelah lagu ini selesai'.",
          at: now - 14 * min,
        },
      ],
    },
    {
      id: "demo_1003",
      ticketNo: 1003,
      type: "issue",
      status: "open",
      title: "Lirik per kata agak telat saat pakai Bluetooth TWS",
      contact: "dina.k@contoh.id",
      appVersion: "1.1.4",
      device: "Samsung Galaxy A54 · Android 14",
      createdAt: now - 1 * day,
      updatedAt: now - 52 * min,
      messages: [
        {
          from: "user",
          body: "Waktu mutar pakai TWS, lirik per kata terasa maju sekitar 200ms dibanding suara di telinga.",
          at: now - 1 * day,
        },
        {
          from: "dev",
          body: "Terima kasih laporannya. Biasanya karena latensi codec Bluetooth. Apakah terjadi di semua lagu atau hanya yang bitrate tinggi?",
          at: now - 6 * hour,
        },
        {
          from: "user",
          body: "Hampir di semua lagu saat TWS terhubung. Di speaker HP normal dan akurat.",
          at: now - 52 * min,
          replyTo: {
            from: "dev",
            body: "Apakah terjadi di semua lagu atau hanya yang bitrate tinggi?",
            at: now - 6 * hour,
          },
        },
      ],
    },
    {
      id: "demo_1002",
      ticketNo: 1002,
      type: "feedback",
      status: "replied",
      title: "Transisi kaca cair terasa sangat mulus di 120 Hz",
      contact: "fajar_n",
      appVersion: "1.1.4",
      device: "POCO X6 Pro · Android 14",
      createdAt: now - 2 * day,
      updatedAt: now - 1 * day,
      messages: [
        {
          from: "user",
          body: "Ukuran APK cuma 19 MB tapi animasi mini player & tab bar-nya lebih halus dari aplikasi berbayar. Mantap!",
          at: now - 2 * day,
        },
        {
          from: "dev",
          body: "Senang mendengarnya! Kami memang menargetkan render adaptif 120 Hz tetap hemat daya.",
          at: now - 1 * day,
        },
      ],
    },
    {
      id: "demo_1001",
      ticketNo: 1001,
      type: "feature",
      status: "closed",
      title: "Impor playlist dari tautan Apple Music",
      contact: "nabila.s",
      appVersion: "1.1.2",
      device: "Pixel 7 · Android 15",
      createdAt: now - 5 * day,
      updatedAt: now - 3 * day,
      messages: [
        {
          from: "user",
          body: "Boleh dukung tempel link playlist Apple Music seperti Spotify?",
          at: now - 5 * day,
        },
        {
          from: "dev",
          body: "Sudah tersedia di rilis v1.1.4! Tinggal tempel tautannya di kolom Cari.",
          at: now - 3 * day,
        },
      ],
    },
  ];
}

/* ---------------- Helpers ---------------- */

function statusOf(t: FeedbackThread): FeedbackStatus {
  return STATUS_LABEL[t.status] ? t.status : "open";
}

function lastMsg(t: FeedbackThread): FeedbackMessage | null {
  return t.messages && t.messages.length ? t.messages[t.messages.length - 1] : null;
}

function isUnread(t: FeedbackThread): boolean {
  const m = lastMsg(t);
  return Boolean(m && m.from !== "dev" && statusOf(t) !== "closed");
}

function fmtClock(ts: number): string {
  return new Date(ts).toLocaleTimeString("id-ID", { hour: "2-digit", minute: "2-digit" });
}

function fmtRelTime(ts: number): string {
  const d = new Date(ts);
  const now = new Date();
  const time = fmtClock(ts);
  if (d.toDateString() === now.toDateString()) return time;
  const y = new Date(now);
  y.setDate(now.getDate() - 1);
  if (d.toDateString() === y.toDateString()) return "Kemarin";
  return d.toLocaleDateString("id-ID", { day: "numeric", month: "short" });
}

function fmtDayLabel(ts: number): string {
  const d = new Date(ts);
  const now = new Date();
  if (d.toDateString() === now.toDateString()) return "Hari ini";
  const y = new Date(now);
  y.setDate(now.getDate() - 1);
  if (d.toDateString() === y.toDateString()) return "Kemarin";
  return d.toLocaleDateString("id-ID", {
    weekday: "long",
    day: "numeric",
    month: "long",
    year: "numeric",
  });
}

function TypeIcon({ type, className = "w-5 h-5" }: { type: FeedbackType; className?: string }) {
  if (type === "feature") return <Lightbulb className={className} />;
  if (type === "issue") return <AlertTriangle className={className} />;
  return <MessageSquare className={className} />;
}

function typeBadgeClass(type: FeedbackType): string {
  if (type === "feature") return "fb-avatar-feature";
  if (type === "issue") return "fb-avatar-issue";
  return "fb-avatar-feedback";
}

/* ---------------- Euristic Geometric Mark ---------------- */
function EuristicMark({ className = "w-6 h-6" }: { className?: string }) {
  return (
    <svg viewBox="0 0 120 120" fill="currentColor" className={className} aria-hidden="true">
      <polygon points="31,22 46,22 28,98 13,98" />
      <polygon points="54,22 103,22 98,40 49,40" />
      <polygon points="47,51 92,51 87,69 42,69" />
      <polygon points="40,80 91,80 86,98 35,98" />
    </svg>
  );
}

/* ---------------- Draggable Liquid Glass Status Segmented Control ---------------- */
function StatusSlider({
  value,
  onChange,
}: {
  value: FeedbackStatus;
  onChange: (next: FeedbackStatus) => void;
}) {
  const activeIdx = Math.max(0, STATUS_LIST.indexOf(value));
  const trackRef = useRef<HTMLDivElement | null>(null);
  const [dragging, setDragging] = useState(false);
  const [pos, setPos] = useState(activeIdx);

  useEffect(() => {
    if (!dragging) setPos(activeIdx);
  }, [activeIdx, dragging]);

  const posFromX = (clientX: number) => {
    const el = trackRef.current;
    if (!el) return activeIdx;
    const rect = el.getBoundingClientRect();
    const inner = rect.width - 8;
    if (inner <= 0) return activeIdx;
    const rel = clientX - (rect.left + 4);
    const cell = inner / STATUS_LIST.length;
    return Math.max(0, Math.min(STATUS_LIST.length - 1, rel / cell - 0.5));
  };

  return (
    <div
      ref={trackRef}
      role="group"
      aria-label="Ubah status tiket"
      onPointerDown={(e) => {
        if (e.button !== 0 && e.pointerType === "mouse") return;
        e.currentTarget.setPointerCapture(e.pointerId);
        setDragging(true);
        setPos(posFromX(e.clientX));
      }}
      onPointerMove={(e) => {
        if (!dragging) return;
        setPos(posFromX(e.clientX));
      }}
      onPointerUp={(e) => {
        if (!dragging) return;
        const idx = Math.round(posFromX(e.clientX));
        setDragging(false);
        setPos(idx);
        const next = STATUS_LIST[idx];
        if (next && next !== value) onChange(next);
        try {
          e.currentTarget.releasePointerCapture(e.pointerId);
        } catch {
          // ignore
        }
      }}
      onPointerCancel={() => {
        setDragging(false);
        setPos(activeIdx);
      }}
      className="fb-seg relative grid grid-cols-3 p-1 rounded-full select-none cursor-grab active:cursor-grabbing shrink-0"
      style={{ touchAction: "pan-y" }}
    >
      <div
        aria-hidden="true"
        className={`fb-seg-lens ${dragging ? "is-dragging" : ""} fb-seg-lens--${
          STATUS_LIST[Math.round(pos)] || value
        }`}
        style={{
          width: "calc((100% - 8px) / 3)",
          left: "4px",
          transform: `translate3d(${pos * 100}%, 0, 0) scale(${
            dragging ? "1.05, 1.12" : "1, 1"
          })`,
        }}
      />
      {STATUS_LIST.map((st, idx) => {
        const isActive = Math.round(pos) === idx;
        return (
          <span
            key={st}
            className={`relative z-10 text-center text-[12px] font-semibold px-3 py-1.5 rounded-full transition-colors whitespace-nowrap ${
              isActive ? "fb-seg-text-active" : "fb-seg-text"
            }`}
          >
            {STATUS_LABEL[st]}
          </span>
        );
      })}
    </div>
  );
}

/* ---------------- Swipe-to-Reply Message Bubble ---------------- */
function MessageBubble({
  message,
  onQuote,
  delayMs,
}: {
  message: FeedbackMessage;
  onQuote: (q: ReplyQuote) => void;
  delayMs: number;
}) {
  const isDev = message.from === "dev";
  const [dx, setDx] = useState(0);
  const [swiping, setSwiping] = useState(false);
  const startRef = useRef<{ x: number; y: number } | null>(null);
  const triggeredRef = useRef(false);

  const handlePointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (e.button !== 0 && e.pointerType === "mouse") return;
    startRef.current = { x: e.clientX, y: e.clientY };
    triggeredRef.current = false;
    setSwiping(true);
  };

  const handlePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!swiping || !startRef.current) return;
    const diffX = e.clientX - startRef.current.x;
    const diffY = Math.abs(e.clientY - startRef.current.y);
    if (diffY > 22 && diffX < 14) {
      setSwiping(false);
      setDx(0);
      return;
    }
    if (diffX > 0) {
      const clamped = Math.min(diffX * 0.82, 74);
      setDx(clamped);
      if (clamped >= 48) triggeredRef.current = true;
    }
  };

  const finish = () => {
    if (!swiping) return;
    if (triggeredRef.current) {
      onQuote({
        from: message.from,
        body: message.body.slice(0, 280),
        at: message.at,
      });
    }
    setSwiping(false);
    setDx(0);
    startRef.current = null;
    triggeredRef.current = false;
  };

  const replyAlpha = Math.min(1, dx / 48);

  return (
    <div
      className={`fb-msg-row flex ${isDev ? "justify-end" : "justify-start"} my-1`}
      style={{ animationDelay: `${delayMs}ms` }}
    >
      <div className="relative flex items-center max-w-[84%] sm:max-w-[70%]">
        {/* Swipe reply icon cue */}
        <div
          aria-hidden="true"
          className="absolute -left-9 w-7 h-7 rounded-full flex items-center justify-center fb-reply-cue pointer-events-none"
          style={{
            opacity: replyAlpha,
            transform: `scale(${0.65 + replyAlpha * 0.35})`,
          }}
        >
          <CornerUpLeft className="w-3.5 h-3.5" />
        </div>

        <div
          onPointerDown={handlePointerDown}
          onPointerMove={handlePointerMove}
          onPointerUp={finish}
          onPointerCancel={finish}
          onDoubleClick={() =>
            onQuote({
              from: message.from,
              body: message.body.slice(0, 280),
              at: message.at,
            })
          }
          style={{
            transform: `translate3d(${dx}px, 0, 0)`,
            transition: swiping ? "none" : "transform 280ms cubic-bezier(0.22, 1, 0.36, 1)",
            touchAction: "pan-y",
          }}
          className={`fb-bubble px-4 py-2.5 text-[14.5px] leading-[1.5] whitespace-pre-wrap break-words cursor-grab active:cursor-grabbing ${
            isDev ? "fb-bubble-dev" : "fb-bubble-user"
          }`}
        >
          {message.replyTo && (
            <div className="fb-quote mb-2 px-2.5 py-1.5 rounded-lg text-[12.5px] leading-[1.35]">
              <div className="font-semibold text-[11px] mb-0.5 fb-quote-author">
                {message.replyTo.from === "dev" ? "Developer" : "Pengguna"}
              </div>
              <div className="line-clamp-2 opacity-85">{message.replyTo.body}</div>
            </div>
          )}
          <div>{message.body}</div>
          <div className="mt-1 flex items-center justify-end gap-1 text-[11px] opacity-70 tabular-nums">
            <span>{fmtClock(message.at)}</span>
            {isDev && <CheckCheck className="w-3.5 h-3.5" />}
          </div>
        </div>
      </div>
    </div>
  );
}

/* ---------------- Main App ---------------- */

export default function App() {
  const [themePref, setThemePref] = useState<"auto" | "light" | "dark">("auto");
  const [systemDark, setSystemDark] = useState(true);

  useEffect(() => {
    const mq = window.matchMedia("(prefers-color-scheme: dark)");
    setSystemDark(mq.matches);
    const onChange = (e: MediaQueryListEvent) => setSystemDark(e.matches);
    mq.addEventListener("change", onChange);
    return () => mq.removeEventListener("change", onChange);
  }, []);

  const isDark = themePref === "dark" || (themePref === "auto" && systemDark);

  const [adminKey, setAdminKey] = useState("");
  const [keyInput, setKeyInput] = useState("");
  const [showKey, setShowKey] = useState(false);
  const [gateBusy, setGateBusy] = useState(false);
  const [gateError, setGateError] = useState("");
  const [gateShake, setGateShake] = useState(false);
  const [mode, setMode] = useState<"gate" | "demo" | "live">("gate");

  const [threads, setThreads] = useState<FeedbackThread[]>([]);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [filter, setFilter] = useState<FilterKey>("all");
  const [query, setQuery] = useState("");
  const [drafts, setDrafts] = useState<Record<string, string>>({});
  const [quote, setQuote] = useState<ReplyQuote | null>(null);
  const [sending, setSending] = useState(false);
  const [refreshing, setRefreshing] = useState(false);
  const [syncText, setSyncText] = useState("Sinkron otomatis");
  const [mobileShowThread, setMobileShowThread] = useState(false);

  const [selecting, setSelecting] = useState(false);
  const [checkedIds, setCheckedIds] = useState<Record<string, boolean>>({});
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [deleting, setDeleting] = useState(false);

  const [toast, setToast] = useState<{ msg: string; err?: boolean } | null>(null);
  const toastTimer = useRef<number | null>(null);
  const searchRef = useRef<HTMLInputElement | null>(null);
  const composerRef = useRef<HTMLTextAreaElement | null>(null);
  const messagesEndRef = useRef<HTMLDivElement | null>(null);

  const notify = useCallback((msg: string, err = false) => {
    setToast({ msg, err });
    if (toastTimer.current) window.clearTimeout(toastTimer.current);
    toastTimer.current = window.setTimeout(() => setToast(null), 2800);
  }, []);

  useEffect(() => {
    return () => {
      if (toastTimer.current) window.clearTimeout(toastTimer.current);
    };
  }, []);

  // API wrapper (keeps exact contract with euristic-server src/worker.js)
  const apiFetch = useCallback(
    async (path: string, key: string, opts: RequestInit = {}) => {
      const res = await fetch(path, {
        ...opts,
        headers: {
          "x-admin-key": key,
          ...(opts.headers || {}),
        },
      });
      const data = await res.json().catch(() => ({ ok: false, error: "bad_response" }));
      return { status: res.status, data };
    },
    []
  );

  const loadThreads = useCallback(
    async (silent = false, overrideKey?: string) => {
      const k = overrideKey ?? adminKey;
      if (mode === "demo" && !overrideKey) {
        if (!silent) {
          setRefreshing(true);
          window.setTimeout(() => {
            setRefreshing(false);
            setSyncText(`Demo · ${fmtClock(Date.now())}`);
            notify("Daftar pratinjau diperbarui.");
          }, 420);
        }
        return;
      }
      if (!k) return;
      if (!silent) setRefreshing(true);
      try {
        const res = await apiFetch("/api/admin/feedback", k);
        setRefreshing(false);
        if (res.status === 401) {
          setMode("gate");
          setAdminKey("");
          try {
            sessionStorage.removeItem("euristic-admin-key");
          } catch {
            // ignore
          }
          notify("Kunci admin tidak valid.", true);
          return;
        }
        if (!res.data?.ok) {
          if (!silent) notify("Gagal memuat inbox.", true);
          return;
        }
        const list: FeedbackThread[] = res.data.threads || [];
        setThreads(list);
        setSyncText(`Sinkron ${fmtClock(Date.now())}`);
      } catch {
        setRefreshing(false);
        if (!silent) notify("Jaringan bermasalah, coba lagi.", true);
      }
    },
    [adminKey, apiFetch, mode, notify]
  );

  // Restore sessionStorage key if deployed on the live Worker
  useEffect(() => {
    let saved = "";
    try {
      saved = sessionStorage.getItem("euristic-admin-key") || "";
    } catch {
      return;
    }
    if (!saved) return;
    apiFetch("/api/admin/feedback", saved)
      .then((res) => {
        if (res.data?.ok) {
          setAdminKey(saved);
          setThreads(res.data.threads || []);
          setMode("live");
          setSyncText(`Sinkron ${fmtClock(Date.now())}`);
        }
      })
      .catch(() => {
        // leave on gate
      });
  }, [apiFetch]);

  // Auto-poll every 12s while live
  useEffect(() => {
    if (mode !== "live") return;
    const id = window.setInterval(() => {
      if (!document.hidden) loadThreads(true);
    }, 12_000);
    return () => window.clearInterval(id);
  }, [mode, loadThreads]);

  // Keyboard shortcuts (Ctrl/Cmd+K search, Escape close drawer/quote/modal)
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        searchRef.current?.focus();
      } else if (e.key === "Escape") {
        if (confirmOpen) setConfirmOpen(false);
        else if (quote) setQuote(null);
        else if (mobileShowThread) setMobileShowThread(false);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [confirmOpen, mobileShowThread, quote]);

  const counts = useMemo(() => {
    const c = { open: 0, replied: 0, closed: 0 };
    threads.forEach((t) => {
      c[statusOf(t)]++;
    });
    return c;
  }, [threads]);

  const visibleThreads = useMemo(() => {
    const q = query.trim().toLowerCase();
    return [...threads]
      .sort((a, b) => b.updatedAt - a.updatedAt)
      .filter((t) => {
        if (filter !== "all") {
          if (filter === "open" || filter === "replied" || filter === "closed") {
            if (statusOf(t) !== filter) return false;
          } else if (t.type !== filter) {
            return false;
          }
        }
        if (!q) return true;
        const hay = [
          `#${t.ticketNo ?? ""}`,
          t.title,
          t.contact ?? "",
          t.device ?? "",
          ...(t.messages || []).map((m) => m.body),
        ]
          .join(" ")
          .toLowerCase();
        return hay.includes(q);
      });
  }, [filter, query, threads]);

  const activeThread = useMemo(
    () => threads.find((t) => t.id === selectedId) ?? null,
    [selectedId, threads]
  );

  const currentDraft = selectedId ? drafts[selectedId] ?? "" : "";

  useEffect(() => {
    if (activeThread) {
      messagesEndRef.current?.scrollIntoView({ behavior: "smooth" });
    }
  }, [activeThread?.id, activeThread?.messages.length]);

  useEffect(() => {
    const ta = composerRef.current;
    if (!ta) return;
    ta.style.height = "auto";
    ta.style.height = `${Math.min(ta.scrollHeight, 136)}px`;
  }, [currentDraft]);

  const triggerShake = () => {
    setGateShake(false);
    window.requestAnimationFrame(() => setGateShake(true));
    window.setTimeout(() => setGateShake(false), 480);
  };

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    const key = keyInput.trim();
    if (!key) {
      setGateError("Masukkan kunci admin terlebih dahulu.");
      triggerShake();
      return;
    }
    setGateBusy(true);
    setGateError("");
    try {
      const res = await apiFetch("/api/admin/feedback", key);
      if (res.status === 401 || !res.data?.ok) {
        setGateError("Kunci admin salah atau tidak cocok.");
        triggerShake();
        return;
      }
      setAdminKey(key);
      try {
        sessionStorage.setItem("euristic-admin-key", key);
      } catch {
        // ignore
      }
      setThreads(res.data.threads || []);
      setMode("live");
      setSyncText(`Sinkron ${fmtClock(Date.now())}`);
    } catch {
      setGateError("Server tidak terjangkau di pratinjau. Gunakan Mode Pratinjau (Demo) di bawah.");
      triggerShake();
    } finally {
      setGateBusy(false);
    }
  };

  const enterDemo = () => {
    const seed = createDemoThreads();
    setThreads(seed);
    setSelectedId(seed[0].id);
    setMode("demo");
    setSyncText("Mode Pratinjau (Demo)");
    notify("Masuk ke mode pratinjau interaktif.");
  };

  const handleLogout = () => {
    setAdminKey("");
    setThreads([]);
    setSelectedId(null);
    setDrafts({});
    setQuote(null);
    setSelecting(false);
    setCheckedIds({});
    setMobileShowThread(false);
    setKeyInput("");
    setMode("gate");
    try {
      sessionStorage.removeItem("euristic-admin-key");
    } catch {
      // ignore
    }
  };

  const handleSelectThread = (id: string) => {
    if (selecting) {
      setCheckedIds((prev) => {
        const next = { ...prev };
        if (next[id]) delete next[id];
        else next[id] = true;
        return next;
      });
      return;
    }
    setSelectedId(id);
    setQuote(null);
    setMobileShowThread(true);
  };

  const handleSend = async () => {
    if (!activeThread || sending) return;
    const body = currentDraft.trim();
    if (!body) return;
    setSending(true);

    if (mode === "demo") {
      const nextMsg: FeedbackMessage = {
        from: "dev",
        body,
        at: Date.now(),
        replyTo: quote ?? null,
      };
      setThreads((prev) =>
        prev.map((t) =>
          t.id === activeThread.id
            ? {
                ...t,
                status: t.status === "open" ? "replied" : t.status,
                updatedAt: Date.now(),
                messages: [...t.messages, nextMsg],
              }
            : t
        )
      );
      setDrafts((prev) => ({ ...prev, [activeThread.id]: "" }));
      setQuote(null);
      setSending(false);
      notify("Balasan terkirim (mode demo).");
      composerRef.current?.focus();
      return;
    }

    try {
      const res = await apiFetch(
        `/api/admin/feedback/${encodeURIComponent(activeThread.id)}/reply`,
        adminKey,
        {
          method: "POST",
          headers: { "content-type": "application/json" },
          body: JSON.stringify(quote ? { body, replyTo: quote } : { body }),
        }
      );
      if (!res.data?.ok) {
        notify("Balasan gagal terkirim.", true);
      } else {
        setThreads((prev) =>
          prev.map((t) => (t.id === activeThread.id ? res.data.thread : t))
        );
        setDrafts((prev) => ({ ...prev, [activeThread.id]: "" }));
        setQuote(null);
        notify("Balasan terkirim ke pengguna.");
        composerRef.current?.focus();
      }
    } catch {
      notify("Jaringan bermasalah, balasan belum terkirim.", true);
    } finally {
      setSending(false);
    }
  };

  const handleStatusChange = async (status: FeedbackStatus) => {
    if (!activeThread || statusOf(activeThread) === status) return;
    if (mode === "demo") {
      setThreads((prev) =>
        prev.map((t) =>
          t.id === activeThread.id ? { ...t, status, updatedAt: Date.now() } : t
        )
      );
      notify(`Status tiket #${activeThread.ticketNo ?? "-"}: ${STATUS_LABEL[status]}.`);
      return;
    }
    try {
      const res = await apiFetch(
        `/api/admin/feedback/${encodeURIComponent(activeThread.id)}/status`,
        adminKey,
        {
          method: "POST",
          headers: { "content-type": "application/json" },
          body: JSON.stringify({ status }),
        }
      );
      if (!res.data?.ok) {
        notify("Status gagal diubah.", true);
        return;
      }
      setThreads((prev) =>
        prev.map((t) => (t.id === activeThread.id ? res.data.thread : t))
      );
      notify(`Status tiket #${activeThread.ticketNo ?? "-"}: ${STATUS_LABEL[status]}.`);
    } catch {
      notify("Jaringan bermasalah.", true);
    }
  };

  const selectedList = Object.keys(checkedIds);

  const handleBatchDelete = async () => {
    if (!selectedList.length) return;
    setDeleting(true);
    if (mode === "demo") {
      setThreads((prev) => prev.filter((t) => !checkedIds[t.id]));
      if (selectedId && checkedIds[selectedId]) {
        setSelectedId(null);
        setMobileShowThread(false);
      }
      setCheckedIds({});
      setSelecting(false);
      setConfirmOpen(false);
      setDeleting(false);
      notify(`${selectedList.length} tiket dihapus (mode demo).`);
      return;
    }
    try {
      const res = await apiFetch("/api/admin/feedback/delete", adminKey, {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ ids: selectedList }),
      });
      if (!res.data?.ok) {
        notify("Gagal menghapus tiket.", true);
      } else {
        setThreads((prev) => prev.filter((t) => !checkedIds[t.id]));
        if (selectedId && checkedIds[selectedId]) {
          setSelectedId(null);
          setMobileShowThread(false);
        }
        setCheckedIds({});
        setSelecting(false);
        setConfirmOpen(false);
        notify(`${res.data.deleted ?? selectedList.length} tiket dihapus.`);
      }
    } catch {
      notify("Jaringan bermasalah, tiket belum terhapus.", true);
    } finally {
      setDeleting(false);
    }
  };

  const cycleTheme = () => {
    setThemePref((p) => {
      const next = p === "auto" ? "dark" : p === "dark" ? "light" : "auto";
      notify(
        next === "auto"
          ? "Tema: ikuti sistem"
          : next === "dark"
          ? "Tema: gelap"
          : "Tema: terang"
      );
      return next;
    });
  };

  return (
    <div
      data-theme={isDark ? "dark" : "light"}
      className="fb-root relative h-[100dvh] overflow-hidden"
    >
      <style>{`
        @import url('https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600;700&display=swap');

        :root {
          color-scheme: light dark;
          --ease: cubic-bezier(0.22, 1, 0.36, 1);
          --accent: #F5B82E;
          --danger: #E53935;
          --ok: #2ECC5E;
        }

        .fb-root[data-theme="dark"] {
          color-scheme: dark;
          --bg: #08080A;
          --surface: #111114;
          --surface-2: #17171B;
          --glass: rgba(17, 17, 20, 0.78);
          --line: rgba(255, 255, 255, 0.08);
          --line-strong: rgba(255, 255, 255, 0.14);
          --ink: #F4F4F5;
          --ink-soft: #A1A1AA;
          --ink-faint: #71717A;
          --input-bg: rgba(0, 0, 0, 0.34);
          --bubble-user: #1A1A1F;
          --bubble-user-line: rgba(255, 255, 255, 0.10);
          --bubble-dev: linear-gradient(155deg, #272318, #1C1911);
          --bubble-dev-line: rgba(245, 184, 46, 0.38);
          --bubble-dev-ink: #F8F6EE;
          --chip-active-bg: #F4F4F5;
          --chip-active-ink: #08080A;
          --glow-1: rgba(229, 57, 53, 0.13);
          --glow-2: rgba(245, 184, 46, 0.10);
          --shadow: 0 30px 90px rgba(0, 0, 0, 0.65), inset 0 1px 0 rgba(255, 255, 255, 0.08);
        }

        .fb-root[data-theme="light"] {
          color-scheme: light;
          --bg: #F5F5F2;
          --surface: #FFFFFF;
          --surface-2: #EFEFE9;
          --glass: rgba(255, 255, 255, 0.84);
          --line: rgba(24, 24, 27, 0.09);
          --line-strong: rgba(24, 24, 27, 0.16);
          --ink: #18181B;
          --ink-soft: #52525B;
          --ink-faint: #71717A;
          --input-bg: rgba(24, 24, 27, 0.045);
          --bubble-user: #FFFFFF;
          --bubble-user-line: rgba(24, 24, 27, 0.10);
          --bubble-dev: linear-gradient(155deg, #FFF5D1, #FBE9A7);
          --bubble-dev-line: rgba(180, 130, 12, 0.35);
          --bubble-dev-ink: #1C1911;
          --chip-active-bg: #18181B;
          --chip-active-ink: #FFFFFF;
          --glow-1: rgba(229, 57, 53, 0.07);
          --glow-2: rgba(245, 184, 46, 0.11);
          --shadow: 0 24px 64px rgba(24, 24, 27, 0.12), inset 0 1px 0 rgba(255, 255, 255, 0.85);
        }

        .fb-root {
          font-family: 'Inter', system-ui, -apple-system, sans-serif;
          background: var(--bg);
          color: var(--ink);
          -webkit-font-smoothing: antialiased;
          transition: background-color 280ms var(--ease), color 280ms var(--ease);
        }

        .fb-ambient {
          position: fixed;
          inset: 0;
          pointer-events: none;
          overflow: hidden;
          z-index: 0;
        }
        .fb-ambient i {
          position: absolute;
          border-radius: 50%;
          filter: blur(110px);
          animation: fbDrift 24s var(--ease) infinite alternate;
        }
        .fb-ambient i:nth-child(1) {
          width: 48vmax; height: 48vmax; left: -14vmax; top: -18vmax;
          background: radial-gradient(circle, var(--glow-1), transparent 68%);
        }
        .fb-ambient i:nth-child(2) {
          width: 46vmax; height: 46vmax; right: -14vmax; bottom: -18vmax;
          background: radial-gradient(circle, var(--glow-2), transparent 68%);
          animation-duration: 30s;
          animation-direction: alternate-reverse;
        }
        @keyframes fbDrift {
          from { transform: translate3d(0, 0, 0) scale(1); }
          to { transform: translate3d(3vmax, 2vmax, 0) scale(1.08); }
        }

        .fb-glass {
          background: var(--glass);
          border: 1px solid var(--line);
          box-shadow: var(--shadow);
          backdrop-filter: blur(22px) saturate(140%);
          -webkit-backdrop-filter: blur(22px) saturate(140%);
        }

        .fb-rise {
          animation: fbRise 560ms var(--ease) both;
        }
        @keyframes fbRise {
          from { opacity: 0; transform: translateY(18px) scale(0.985); }
          to { opacity: 1; transform: translateY(0) scale(1); }
        }

        .fb-shake {
          animation: fbShake 440ms var(--ease);
        }
        @keyframes fbShake {
          0%, 100% { transform: translateX(0); }
          20% { transform: translateX(-8px); }
          45% { transform: translateX(7px); }
          70% { transform: translateX(-4px); }
          90% { transform: translateX(2px); }
        }

        .fb-input {
          background: var(--input-bg);
          border: 1px solid var(--line);
          color: var(--ink);
          transition: border-color 220ms var(--ease), box-shadow 220ms var(--ease);
        }
        .fb-input:focus {
          outline: none;
          border-color: rgba(245, 184, 46, 0.55);
          box-shadow: 0 0 0 3px rgba(245, 184, 46, 0.14);
        }

        .fb-ticket {
          position: relative;
          border: 1px solid transparent;
          border-radius: 16px;
          transition: background-color 200ms var(--ease), border-color 200ms var(--ease), transform 180ms var(--ease);
          animation: fbItemIn 400ms var(--ease) both;
        }
        @keyframes fbItemIn {
          from { opacity: 0; transform: translateY(8px); }
          to { opacity: 1; transform: translateY(0); }
        }
        .fb-ticket:hover {
          background: rgba(128, 128, 138, 0.08);
        }
        .fb-ticket.is-active {
          background: rgba(245, 184, 46, 0.10);
          border-color: rgba(245, 184, 46, 0.28);
        }
        .fb-ticket.is-checked {
          background: rgba(229, 57, 53, 0.10);
          border-color: rgba(229, 57, 53, 0.32);
        }
        .fb-ticket.is-unread::before {
          content: "";
          position: absolute;
          left: 0; top: 14px; bottom: 14px;
          width: 3px;
          border-radius: 99px;
          background: var(--accent);
        }

        .fb-avatar-feature {
          background: rgba(245, 184, 46, 0.16);
          color: #D99B0E;
          border: 1px solid rgba(245, 184, 46, 0.28);
        }
        .fb-avatar-issue {
          background: rgba(229, 57, 53, 0.15);
          color: #E53935;
          border: 1px solid rgba(229, 57, 53, 0.28);
        }
        .fb-avatar-feedback {
          background: rgba(128, 128, 138, 0.14);
          color: var(--ink);
          border: 1px solid var(--line-strong);
        }

        .fb-chip {
          background: transparent;
          border: 1px solid var(--line);
          color: var(--ink-soft);
          transition: all 200ms var(--ease);
        }
        .fb-chip:hover {
          color: var(--ink);
          border-color: var(--line-strong);
        }
        .fb-chip.is-active {
          background: var(--chip-active-bg);
          color: var(--chip-active-ink);
          border-color: transparent;
        }

        .fb-seg {
          background: var(--input-bg);
          border: 1px solid var(--line);
          min-width: 228px;
        }
        .fb-seg-lens {
          position: absolute;
          top: 4px; bottom: 4px;
          border-radius: 999px;
          pointer-events: none;
          transition: transform 340ms var(--ease), background 240ms var(--ease);
          box-shadow: 0 4px 14px rgba(0, 0, 0, 0.20), inset 0 1px 0 rgba(255, 255, 255, 0.35);
        }
        .fb-seg-lens.is-dragging {
          transition: transform 40ms linear;
        }
        .fb-seg-lens--open {
          background: #F5B82E;
        }
        .fb-seg-lens--replied {
          background: #2ECC5E;
        }
        .fb-seg-lens--closed {
          background: #71717A;
        }
        .fb-seg-text {
          color: var(--ink-soft);
        }
        .fb-seg-text-active {
          color: #08080A;
        }

        .fb-msg-row {
          animation: fbMsgIn 360ms var(--ease) both;
        }
        @keyframes fbMsgIn {
          from { opacity: 0; transform: translateY(10px) scale(0.98); }
          to { opacity: 1; transform: translateY(0) scale(1); }
        }
        .fb-bubble-user {
          background: var(--bubble-user);
          border: 1px solid var(--bubble-user-line);
          border-radius: 18px 18px 18px 6px;
          color: var(--ink);
        }
        .fb-bubble-dev {
          background: var(--bubble-dev);
          border: 1px solid var(--bubble-dev-line);
          border-radius: 18px 18px 6px 18px;
          color: var(--bubble-dev-ink);
        }
        .fb-quote {
          background: rgba(128, 128, 138, 0.12);
          border-left: 3px solid var(--accent);
        }
        .fb-quote-author {
          color: var(--accent);
        }
        .fb-reply-cue {
          background: var(--surface-2);
          border: 1px solid var(--line-strong);
          color: var(--ink);
        }

        .fb-thread-pane {
          transition: transform 380ms var(--ease);
        }
        @media (max-width: 860px) {
          .fb-thread-pane {
            position: fixed;
            inset: 0;
            z-index: 30;
            background: var(--bg);
            transform: translateX(102%);
          }
          .fb-thread-pane.is-open {
            transform: translateX(0);
          }
        }

        .fb-scroll {
          scrollbar-width: thin;
          scrollbar-color: rgba(128, 128, 138, 0.25) transparent;
        }
        .fb-scroll::-webkit-scrollbar { width: 5px; }
        .fb-scroll::-webkit-scrollbar-thumb {
          background: rgba(128, 128, 138, 0.25);
          border-radius: 99px;
        }

        .fb-toast {
          animation: fbToast 260ms var(--ease);
        }
        @keyframes fbToast {
          from { opacity: 0; transform: translate(-50%, 10px) scale(0.96); }
          to { opacity: 1; transform: translate(-50%, 0) scale(1); }
        }

        .fb-modal-back {
          animation: fbFade 220ms var(--ease);
        }
        @keyframes fbFade {
          from { opacity: 0; }
          to { opacity: 1; }
        }

        .fb-pulse {
          animation: fbPulse 2.2s infinite;
        }
        @keyframes fbPulse {
          0% { box-shadow: 0 0 0 0 rgba(46, 204, 94, 0.45); }
          70% { box-shadow: 0 0 0 7px rgba(46, 204, 94, 0); }
          100% { box-shadow: 0 0 0 0 rgba(46, 204, 94, 0); }
        }

        @media (prefers-reduced-motion: reduce) {
          *, *::before, *::after {
            animation-duration: 0.01ms !important;
            animation-iteration-count: 1 !important;
            transition-duration: 0.01ms !important;
          }
        }
      `}</style>

      {/* Ambient Background */}
      <div className="fb-ambient" aria-hidden="true">
        <i />
        <i />
      </div>

      {/* ---------------- LOGIN GATE ---------------- */}
      {mode === "gate" ? (
        <main className="relative z-10 h-full grid place-items-center p-5">
          <form
            onSubmit={handleLogin}
            className={`fb-glass fb-rise ${gateShake ? "fb-shake" : ""} w-full max-w-[400px] rounded-[28px] p-8 text-center`}
          >
            <div className="mx-auto mb-5 w-16 h-16 rounded-[20px] bg-[#141418] border border-white/15 text-[#F4F4F5] grid place-items-center shadow-xl">
              <EuristicMark className="w-9 h-9" />
            </div>

            <h1 className="text-[24px] font-bold tracking-[-0.025em]">Inbox Feedback</h1>
            <p className="mt-1.5 text-[14px]" style={{ color: "var(--ink-soft)" }}>
              Request fitur, feedback, dan issue dari pengguna Euristic.
            </p>

            <div className="relative mt-6 text-left">
              <input
                type={showKey ? "text" : "password"}
                value={keyInput}
                onChange={(e) => setKeyInput(e.target.value)}
                placeholder="Kunci admin"
                aria-label="Kunci admin"
                autoComplete="current-password"
                className="fb-input w-full rounded-2xl py-3.5 pl-4 pr-12 text-[15px]"
              />
              <button
                type="button"
                onClick={() => setShowKey((s) => !s)}
                aria-label="Tampilkan kunci"
                className="absolute right-2 top-1/2 -translate-y-1/2 w-9 h-9 rounded-xl grid place-items-center opacity-70 hover:opacity-100 transition-opacity"
              >
                {showKey ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
              </button>
            </div>

            <button
              type="submit"
              disabled={gateBusy}
              className="mt-3.5 w-full py-3.5 rounded-2xl font-semibold text-[15px] bg-[#F5B82E] hover:bg-[#FFC947] text-[#08080A] transition-all active:scale-[0.98] disabled:opacity-60"
            >
              {gateBusy ? "Membuka…" : "Buka inbox"}
            </button>

            <button
              type="button"
              onClick={enterDemo}
              className="mt-2.5 w-full py-3 rounded-2xl text-[14px] font-medium transition-colors"
              style={{
                border: "1px solid var(--line)",
                color: "var(--ink-soft)",
              }}
            >
              Masuk Mode Pratinjau (Demo)
            </button>

            {gateError && (
              <p role="alert" className="mt-3 text-[13px] font-medium text-[#E53935]">
                {gateError}
              </p>
            )}

            <div className="mt-5 flex items-center justify-center">
              <button
                type="button"
                onClick={cycleTheme}
                className="inline-flex items-center gap-1.5 text-[12px] px-3 py-1.5 rounded-full"
                style={{ border: "1px solid var(--line)", color: "var(--ink-soft)" }}
              >
                {isDark ? <Moon className="w-3.5 h-3.5" /> : <Sun className="w-3.5 h-3.5" />}
                Tema: {themePref === "auto" ? "Otomatis" : themePref === "dark" ? "Gelap" : "Terang"}
              </button>
            </div>
          </form>
        </main>
      ) : (
        /* ---------------- MAIN INBOX SHELL ---------------- */
        <div className="relative z-10 h-full p-0 md:p-4">
          <div className="fb-glass fb-rise h-full max-w-[1340px] mx-auto md:rounded-[28px] overflow-hidden grid md:grid-cols-[368px_1fr]">
            {/* SIDEBAR */}
            <aside
              className="flex flex-col min-h-0 min-w-0"
              style={{ borderRight: "1px solid var(--line)" }}
            >
              <div className="p-4 sm:p-5 pb-3">
                <div className="flex items-center gap-3">
                  <div className="w-10 h-10 rounded-[13px] bg-[#141418] border border-white/15 text-[#F4F4F5] grid place-items-center shrink-0">
                    <EuristicMark className="w-5 h-5" />
                  </div>
                  <div className="min-w-0">
                    <h1 className="text-[16px] font-bold tracking-[-0.02em] leading-tight truncate">
                      Inbox Feedback
                    </h1>
                    <p className="text-[12px]" style={{ color: "var(--ink-faint)" }}>
                      Euristic · {mode === "demo" ? "pratinjau demo" : "developer"}
                    </p>
                  </div>
                  <div className="ml-auto flex items-center gap-1">
                    <button
                      type="button"
                      onClick={cycleTheme}
                      aria-label="Ganti tema"
                      className="w-9 h-9 rounded-xl grid place-items-center hover:bg-white/10 transition-colors"
                      style={{ color: "var(--ink-soft)" }}
                    >
                      {isDark ? <Moon className="w-4 h-4" /> : <Sun className="w-4 h-4" />}
                    </button>
                    <button
                      type="button"
                      onClick={() => loadThreads(false)}
                      aria-label="Muat ulang"
                      className="w-9 h-9 rounded-xl grid place-items-center hover:bg-white/10 transition-colors"
                      style={{ color: "var(--ink-soft)" }}
                    >
                      <RefreshCw className={`w-4 h-4 ${refreshing ? "animate-spin" : ""}`} />
                    </button>
                  </div>
                </div>

                {/* Stat Counters */}
                <div className="grid grid-cols-3 gap-2 mt-4">
                  {[
                    { key: "open" as const, label: "Terbuka", val: counts.open, dot: "#F5B82E" },
                    { key: "replied" as const, label: "Dibalas", val: counts.replied, dot: "#2ECC5E" },
                    { key: "closed" as const, label: "Ditutup", val: counts.closed, dot: "#71717A" },
                  ].map((s) => (
                    <button
                      key={s.key}
                      type="button"
                      onClick={() => setFilter(filter === s.key ? "all" : s.key)}
                      className="text-left rounded-2xl px-3 py-2.5 transition-all hover:scale-[1.02] active:scale-[0.98]"
                      style={{
                        background:
                          filter === s.key ? "rgba(245,184,46,0.12)" : "var(--input-bg)",
                        border: `1px solid ${
                          filter === s.key ? "rgba(245,184,46,0.35)" : "var(--line)"
                        }`,
                      }}
                    >
                      <div className="text-[20px] font-bold leading-none tabular-nums">
                        {s.val}
                      </div>
                      <div
                        className="mt-1.5 flex items-center gap-1.5 text-[10.5px] font-semibold uppercase tracking-wider"
                        style={{ color: "var(--ink-soft)" }}
                      >
                        <span
                          className="w-1.5 h-1.5 rounded-full shrink-0"
                          style={{ background: s.dot }}
                        />
                        {s.label}
                      </div>
                    </button>
                  ))}
                </div>

                {/* Search */}
                <div className="relative mt-3.5">
                  <Search
                    className="w-4 h-4 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none"
                    style={{ color: "var(--ink-faint)" }}
                  />
                  <input
                    ref={searchRef}
                    type="search"
                    value={query}
                    onChange={(e) => setQuery(e.target.value)}
                    placeholder="Cari tiket, judul, isi pesan…"
                    aria-label="Cari tiket"
                    className="fb-input w-full rounded-full py-2.5 pl-10 pr-4 text-[13.5px]"
                  />
                </div>

                {/* Filter Chips */}
                <div className="flex flex-wrap gap-1.5 mt-3">
                  {(
                    [
                      ["all", "Semua"],
                      ["feature", "Fitur"],
                      ["feedback", "Feedback"],
                      ["issue", "Issue"],
                    ] as [FilterKey, string][]
                  ).map(([k, label]) => (
                    <button
                      key={k}
                      type="button"
                      onClick={() => setFilter(k)}
                      className={`fb-chip px-3 py-1 rounded-full text-[12px] font-semibold ${
                        filter === k ? "is-active" : ""
                      }`}
                    >
                      {label}
                    </button>
                  ))}
                </div>
              </div>

              {/* Ticket List */}
              <div className="fb-scroll flex-1 overflow-y-auto px-2.5 pb-3 space-y-1 min-h-0">
                {!visibleThreads.length ? (
                  <div className="py-14 px-6 text-center" style={{ color: "var(--ink-soft)" }}>
                    <div className="mx-auto mb-3 w-12 h-12 rounded-2xl grid place-items-center opacity-50" style={{ background: "var(--input-bg)" }}>
                      <EuristicMark className="w-6 h-6" />
                    </div>
                    <p className="text-[14px] font-semibold" style={{ color: "var(--ink)" }}>
                      Tidak ada tiket cocok
                    </p>
                    <p className="text-[12.5px] mt-1">Coba kata kunci atau filter lain.</p>
                  </div>
                ) : (
                  visibleThreads.map((t, idx) => {
                    const m = lastMsg(t);
                    const unread = isUnread(t);
                    const st = statusOf(t);
                    const isChecked = Boolean(checkedIds[t.id]);
                    const isActive = t.id === selectedId && !selecting;
                    return (
                      <button
                        key={t.id}
                        type="button"
                        onClick={() => handleSelectThread(t.id)}
                        style={{ animationDelay: `${Math.min(idx * 35, 240)}ms` }}
                        className={`fb-ticket w-full flex items-start gap-3 p-3 text-left ${
                          isActive ? "is-active" : ""
                        } ${isChecked ? "is-checked" : ""} ${unread ? "is-unread" : ""}`}
                      >
                        {selecting && (
                          <span
                            className="mt-2.5 w-5 h-5 rounded-md grid place-items-center shrink-0 border"
                            style={{
                              background: isChecked ? "#E53935" : "transparent",
                              borderColor: isChecked ? "#E53935" : "var(--line-strong)",
                              color: "#FFF",
                            }}
                          >
                            {isChecked && <Check className="w-3.5 h-3.5" />}
                          </span>
                        )}
                        <div
                          className={`w-10 h-10 rounded-[13px] grid place-items-center shrink-0 ${typeBadgeClass(
                            t.type
                          )}`}
                        >
                          <TypeIcon type={t.type} className="w-4 h-4" />
                        </div>
                        <div className="min-w-0 flex-1">
                          <div className="flex items-baseline gap-2">
                            <span className="font-semibold text-[13.5px] truncate flex-1">
                              {t.title}
                            </span>
                            <span
                              className="text-[11px] shrink-0 tabular-nums font-medium"
                              style={{ color: unread ? "var(--accent)" : "var(--ink-faint)" }}
                            >
                              {fmtRelTime(t.updatedAt)}
                            </span>
                          </div>
                          <p
                            className="text-[12.5px] truncate mt-0.5"
                            style={{ color: "var(--ink-soft)" }}
                          >
                            {m ? (m.from === "dev" ? `Kamu: ${m.body}` : m.body) : ""}
                          </p>
                          <div className="flex items-center gap-1.5 mt-2">
                            <span
                              className="text-[10.5px] font-semibold px-2 py-0.5 rounded-full"
                              style={{
                                background:
                                  st === "open"
                                    ? "rgba(245,184,46,0.16)"
                                    : st === "replied"
                                    ? "rgba(46,204,94,0.15)"
                                    : "rgba(128,128,138,0.16)",
                                color:
                                  st === "open"
                                    ? "#D99B0E"
                                    : st === "replied"
                                    ? "#22A94D"
                                    : "var(--ink-soft)",
                              }}
                            >
                              {STATUS_LABEL[st]}
                            </span>
                            <span className="text-[11px] tabular-nums" style={{ color: "var(--ink-faint)" }}>
                              #{t.ticketNo ?? "-"} · {TYPE_LABEL[t.type]}
                            </span>
                            {unread && (
                              <span className="ml-auto w-2 h-2 rounded-full bg-[#F5B82E]" />
                            )}
                          </div>
                        </div>
                      </button>
                    );
                  })
                )}
              </div>

              {/* Bulk Select Bar */}
              {selecting && (
                <div
                  className="px-3.5 py-2.5 flex items-center gap-2 text-[12.5px] font-semibold"
                  style={{ borderTop: "1px solid var(--line)", background: "var(--input-bg)" }}
                >
                  <span className="flex-1 tabular-nums">{selectedList.length} dipilih</span>
                  <button
                    type="button"
                    onClick={() => {
                      const next: Record<string, boolean> = {};
                      visibleThreads.forEach((t) => (next[t.id] = true));
                      setCheckedIds(next);
                    }}
                    className="px-3 py-1.5 rounded-full"
                    style={{ border: "1px solid var(--line)" }}
                  >
                    Semua
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      setSelecting(false);
                      setCheckedIds({});
                    }}
                    className="px-3 py-1.5 rounded-full"
                    style={{ border: "1px solid var(--line)" }}
                  >
                    Batal
                  </button>
                  <button
                    type="button"
                    disabled={!selectedList.length}
                    onClick={() => setConfirmOpen(true)}
                    className="px-3 py-1.5 rounded-full bg-[#E53935] text-white disabled:opacity-40 inline-flex items-center gap-1"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                    Hapus
                  </button>
                </div>
              )}

              {/* Sidebar Footer */}
              <div
                className="px-4 py-3 flex items-center gap-2 text-[12px]"
                style={{ borderTop: "1px solid var(--line)", color: "var(--ink-soft)" }}
              >
                <span className="w-2 h-2 rounded-full bg-[#2ECC5E] fb-pulse shrink-0" />
                <span className="truncate font-medium">{syncText}</span>
                <button
                  type="button"
                  onClick={() => {
                    setSelecting((s) => !s);
                    setCheckedIds({});
                  }}
                  className="ml-auto inline-flex items-center gap-1 px-2.5 py-1.5 rounded-full font-semibold hover:bg-white/10 transition-colors"
                  style={{ border: "1px solid var(--line)" }}
                >
                  <CheckSquare className="w-3.5 h-3.5" />
                  Pilih
                </button>
                <button
                  type="button"
                  onClick={handleLogout}
                  aria-label="Keluar"
                  className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-full font-semibold hover:text-[#E53935] transition-colors"
                  style={{ border: "1px solid var(--line)" }}
                >
                  <LogOut className="w-3.5 h-3.5" />
                </button>
              </div>
            </aside>

            {/* THREAD PANE */}
            <section
              className={`fb-thread-pane flex flex-col min-h-0 min-w-0 ${
                mobileShowThread && activeThread ? "is-open" : ""
              }`}
            >
              {!activeThread ? (
                <div className="flex-1 grid place-items-center p-8 text-center">
                  <div>
                    <div
                      className="mx-auto mb-5 w-20 h-20 rounded-[24px] grid place-items-center opacity-70"
                      style={{ background: "var(--input-bg)", border: "1px solid var(--line)" }}
                    >
                      <EuristicMark className="w-10 h-10" />
                    </div>
                    <h2 className="text-[20px] font-bold tracking-[-0.02em]">
                      Pilih tiket untuk membalas
                    </h2>
                    <p className="mt-1.5 text-[14px] max-w-[320px] mx-auto" style={{ color: "var(--ink-soft)" }}>
                      Balasanmu muncul langsung di aplikasi pengirim. Geser bubble pesan ke kanan untuk mengutip.
                    </p>
                  </div>
                </div>
              ) : (
                <>
                  {/* Thread Header */}
                  <header
                    className="px-4 sm:px-6 py-4 flex flex-col sm:flex-row sm:items-center gap-3 shrink-0"
                    style={{
                      borderBottom: "1px solid var(--line)",
                      background: "var(--glass)",
                    }}
                  >
                    <div className="flex items-start gap-3 min-w-0 flex-1">
                      <button
                        type="button"
                        onClick={() => setMobileShowThread(false)}
                        aria-label="Kembali"
                        className="md:hidden w-9 h-9 rounded-xl grid place-items-center shrink-0"
                        style={{ border: "1px solid var(--line)" }}
                      >
                        <ArrowLeft className="w-4 h-4" />
                      </button>
                      <div
                        className={`w-10 h-10 rounded-[13px] grid place-items-center shrink-0 ${typeBadgeClass(
                          activeThread.type
                        )}`}
                      >
                        <TypeIcon type={activeThread.type} className="w-4 h-4" />
                      </div>
                      <div className="min-w-0 flex-1">
                        <h2 className="text-[16px] font-bold tracking-[-0.015em] truncate">
                          {activeThread.title}
                        </h2>
                        <div
                          className="mt-0.5 flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[12px]"
                          style={{ color: "var(--ink-soft)" }}
                        >
                          <span className="tabular-nums">
                            #{activeThread.ticketNo ?? "-"} · {TYPE_LABEL[activeThread.type]}
                          </span>
                          {activeThread.device && (
                            <span className="inline-flex items-center gap-1">
                              <Smartphone className="w-3 h-3" />
                              {activeThread.device}
                            </span>
                          )}
                          {activeThread.contact && (
                            <span className="inline-flex items-center gap-1">
                              <User className="w-3 h-3" />
                              {activeThread.contact}
                            </span>
                          )}
                        </div>
                      </div>
                    </div>

                    {/* Draggable Liquid Glass Status Slider */}
                    <StatusSlider
                      value={statusOf(activeThread)}
                      onChange={handleStatusChange}
                    />
                  </header>

                  {/* Messages */}
                  <div className="fb-scroll flex-1 overflow-y-auto px-4 sm:px-7 py-5 min-h-0">
                    {(() => {
                      let lastDay = "";
                      return activeThread.messages.map((m, idx) => {
                        const dayKey = new Date(m.at).toDateString();
                        const showSep = dayKey !== lastDay;
                        if (showSep) lastDay = dayKey;
                        return (
                          <React.Fragment key={`${activeThread.id}-${idx}-${m.at}`}>
                            {showSep && (
                              <div className="flex justify-center my-4">
                                <span
                                  className="text-[11px] font-semibold px-3 py-1 rounded-full"
                                  style={{
                                    background: "var(--input-bg)",
                                    border: "1px solid var(--line)",
                                    color: "var(--ink-soft)",
                                  }}
                                >
                                  {fmtDayLabel(m.at)}
                                </span>
                              </div>
                            )}
                            <MessageBubble
                              message={m}
                              onQuote={(q) => {
                                setQuote(q);
                                composerRef.current?.focus();
                              }}
                              delayMs={Math.min(idx * 35, 220)}
                            />
                          </React.Fragment>
                        );
                      });
                    })()}
                    <div ref={messagesEndRef} />
                  </div>

                  {/* Composer */}
                  <div className="px-4 sm:px-6 pb-4 pt-2 shrink-0">
                    {quote && (
                      <div
                        className="fb-rise mb-2 px-3 py-2 rounded-2xl flex items-center gap-3 text-[13px]"
                        style={{
                          background: "var(--input-bg)",
                          border: "1px solid var(--line)",
                          borderLeft: "3px solid var(--accent)",
                        }}
                      >
                        <div className="min-w-0 flex-1">
                          <div className="text-[11px] font-semibold text-[#F5B82E]">
                            Membalas {quote.from === "dev" ? "Developer" : "Pengguna"}
                          </div>
                          <div className="truncate opacity-85">{quote.body}</div>
                        </div>
                        <button
                          type="button"
                          onClick={() => setQuote(null)}
                          aria-label="Batalkan kutipan"
                          className="w-7 h-7 rounded-full grid place-items-center hover:bg-white/10"
                        >
                          <X className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    )}

                    <div
                      className="flex items-end gap-2.5 pl-4 pr-2 py-2 rounded-[26px]"
                      style={{
                        background: "var(--surface)",
                        border: "1px solid var(--line-strong)",
                        boxShadow: "0 10px 30px rgba(0,0,0,0.16)",
                      }}
                    >
                      <textarea
                        ref={composerRef}
                        rows={1}
                        value={currentDraft}
                        onChange={(e) =>
                          setDrafts((prev) => ({
                            ...prev,
                            [activeThread.id]: e.target.value,
                          }))
                        }
                        onKeyDown={(e) => {
                          if (e.key === "Enter" && !e.shiftKey) {
                            e.preventDefault();
                            handleSend();
                          }
                        }}
                        placeholder="Balas sebagai developer…"
                        className="flex-1 bg-transparent resize-none py-2 text-[14.5px] leading-[1.45] max-h-[136px] focus:outline-none"
                        style={{ color: "var(--ink)" }}
                      />
                      <button
                        type="button"
                        disabled={!currentDraft.trim() || sending}
                        onClick={handleSend}
                        aria-label="Kirim balasan"
                        className="w-10 h-10 rounded-full grid place-items-center shrink-0 bg-[#F5B82E] hover:bg-[#FFC947] text-[#08080A] transition-all active:scale-90 disabled:opacity-35 disabled:bg-neutral-500 disabled:text-white"
                      >
                        <Send className="w-4 h-4 translate-x-[1px]" />
                      </button>
                    </div>
                    <p
                      className="hidden sm:block text-center text-[11px] mt-2"
                      style={{ color: "var(--ink-faint)" }}
                    >
                      Enter kirim · Shift+Enter baris baru · Geser atau klik ganda pesan untuk mengutip · Ctrl+K cari
                    </p>
                  </div>
                </>
              )}
            </section>
          </div>
        </div>
      )}

      {/* Confirmation Modal */}
      {confirmOpen && (
        <div
          role="alertdialog"
          aria-modal="true"
          onClick={() => !deleting && setConfirmOpen(false)}
          className="fb-modal-back fixed inset-0 z-50 grid place-items-center p-5 bg-black/60 backdrop-blur-md"
        >
          <div
            onClick={(e) => e.stopPropagation()}
            className="fb-glass fb-rise w-full max-w-[380px] rounded-[26px] p-6 text-center"
          >
            <h3 className="text-[18px] font-bold">Hapus {selectedList.length} tiket?</h3>
            <p className="mt-2 text-[13.5px] leading-[1.55]" style={{ color: "var(--ink-soft)" }}>
              Percakapan yang dipilih akan dihapus permanen dari inbox dan tidak bisa dikembalikan.
            </p>
            <div className="mt-5 flex gap-2.5">
              <button
                type="button"
                disabled={deleting}
                onClick={() => setConfirmOpen(false)}
                className="flex-1 py-2.5 rounded-full text-[14px] font-semibold"
                style={{ border: "1px solid var(--line-strong)" }}
              >
                Batal
              </button>
              <button
                type="button"
                disabled={deleting}
                onClick={handleBatchDelete}
                className="flex-1 py-2.5 rounded-full text-[14px] font-semibold bg-[#E53935] text-white hover:opacity-90 disabled:opacity-50"
              >
                {deleting ? "Menghapus…" : "Hapus"}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Toast */}
      {toast && (
        <div
          role="status"
          className="fb-toast fb-glass fixed bottom-5 left-1/2 -translate-x-1/2 z-50 inline-flex items-center gap-2 rounded-full px-4 py-2.5 text-[13px] font-semibold"
          style={{
            borderColor: toast.err ? "rgba(229, 57, 53, 0.45)" : "var(--line-strong)",
            color: toast.err ? "#E53935" : "var(--ink)",
          }}
        >
          {toast.err ? (
            <AlertTriangle className="w-4 h-4 shrink-0" />
          ) : (
            <Check className="w-4 h-4 text-[#2ECC5E] shrink-0" />
          )}
          {toast.msg}
        </div>
      )}
    </div>
  );
}
