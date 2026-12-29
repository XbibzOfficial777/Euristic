// Deteksi ABI device pengunjung website Euristic — multi-sinyal lintas browser.
//
// Urutan sinyal nyata:
// 1. Client Hints high-entropy (architecture + bitness) -> "pasti".
//    Brave menyembunyikan architecture/bitness; Firefox tidak mendukung userAgentData.
// 2. navigator.platform / navigator.oscpu (khusus Firefox / WebKit / Gecko) -> "perkiraan".
//    Firefox Android sering melaporkan "Linux aarch64", "Linux armv8l", atau "Linux armv7l".
// 3. Token arsitektur di User-Agent (aarch64/armv7l/x86_64/i686) -> "perkiraan".
// 4. GPU WebGL UNMASKED_RENDERER (WebGL1/WebGL2 + loseContext bersih):
//    Mali/Adreno/PowerVR/Immortalis/Xclipse/Tegra = SoC ARM; Intel/AMD/NVIDIA = x86.
// 5. Android modern (8+) layar sentuh (maxTouchPoints > 0 / pointer: coarse / mobile)
//    tanpa sinyal bertentangan -> arm64-v8a "perkiraan-kuat".
// Fallback "Maaf, Euristic belum bisa di device anda" HANYA bila bukan
// Android atau sinyal benar-benar bertentangan.

export type AbiKey = "arm64-v8a" | "armeabi-v7a" | "x86_64" | "x86";

export interface AbiHints {
  architecture?: string;
  bitness?: string;
  platform?: string;
  platformVersion?: string;
  model?: string;
  mobile?: boolean;
}

export interface AbiSignals {
  webglRenderer?: string;
  maxTouchPoints?: number;
  navigatorPlatform?: string;
  oscpu?: string;
  pointerCoarse?: boolean;
}

export type AbiConfidence =
  | "pasti"
  | "perkiraan-kuat"
  | "perkiraan"
  | "tidak-diketahui";

export interface AbiDetection {
  abi: AbiKey | null;
  supported: boolean;
  detected: boolean;
  confidence: AbiConfidence;
  summary: string;
  reason: string;
  note: string;
}

export const ABI_ORDER: AbiKey[] = ["arm64-v8a", "armeabi-v7a", "x86_64", "x86"];

export function fromHints(arch?: string, bitness?: string): AbiKey | null {
  const a = String(arch ?? "").toLowerCase();
  const b = String(bitness ?? "");
  if (a === "arm" || a === "arm64" || a === "aarch64") {
    if (b === "64" || a !== "arm") return "arm64-v8a";
    if (b === "32") return "armeabi-v7a";
    return null;
  }
  if (a === "x86" || a === "x86_64" || a === "amd64") {
    if (b === "64" || a !== "x86") return "x86_64";
    if (b === "32") return "x86";
    return null;
  }
  return null;
}

export function fromPlatformString(str?: string): AbiKey | null {
  const s = String(str ?? "").toLowerCase();
  if (!s) return null;
  if (/aarch64|arm64/.test(s)) return "arm64-v8a";
  if (/armeabi|armv7|armhf/.test(s)) return "armeabi-v7a";
  // armv8l bisa muncul di HP 64-bit yang menjalankan browser 32-bit;
  // tandai sebagai armeabi-v7a hanya bila tidak ada sinyal GPU/versi 64-bit.
  if (/armv8l/.test(s)) return "armeabi-v7a";
  if (/x86_64|amd64|win64|wow64/.test(s)) return "x86_64";
  if (/i686|i386|\bx86\b/.test(s)) return "x86";
  return null;
}

export function fromUserAgent(ua: string): AbiKey | null {
  const u = ua.toLowerCase();
  if (/aarch64|arm64/.test(u)) return "arm64-v8a";
  if (/armeabi|armv7|armv8l|armhf/.test(u)) return "armeabi-v7a";
  if (/x86_64|amd64/.test(u)) return "x86_64";
  if (/i686|i386|\bx86\b/.test(u)) return "x86";
  return null;
}

export function gpuFamily(renderer?: string): "arm" | "x86" | null {
  const r = String(renderer ?? "").toLowerCase();
  if (!r || /swiftshader|llvmpipe|software/.test(r)) return null;
  if (/mali|adreno|powervr|immortalis|xclipse|tegra|videocore|vivante|apple gpu|apple m\d/.test(r))
    return "arm";
  if (/intel|amd|radeon|nvidia|geforce|quadro/.test(r)) return "x86";
  return null;
}

function androidVersion(hints: AbiHints, ua: string): number | null {
  const pv = parseFloat(String(hints.platformVersion ?? ""));
  if (Number.isFinite(pv) && pv > 0) return pv;
  const m = /android[ /](\d+(?:\.\d+)?)/i.exec(ua);
  return m ? parseFloat(m[1]) : null;
}

function unsupported(
  confidence: AbiConfidence,
  summary: string,
  reason: string
): AbiDetection {
  return { abi: null, supported: false, detected: false, confidence, summary, reason, note: reason };
}

function familyOf(abi: AbiKey): "arm" | "x86" {
  return abi.startsWith("arm") ? "arm" : "x86";
}

export function readWebglRenderer(): string {
  try {
    const canvas = document.createElement("canvas");
    const gl =
      (canvas.getContext("webgl2") as WebGLRenderingContext | null) ||
      (canvas.getContext("webgl") as WebGLRenderingContext | null) ||
      (canvas.getContext("experimental-webgl") as WebGLRenderingContext | null);
    if (!gl) return "";
    const ext = gl.getExtension("WEBGL_debug_renderer_info");
    const renderer = ext ? String(gl.getParameter(ext.UNMASKED_RENDERER_WEBGL) || "") : "";
    const lose = gl.getExtension("WEBGL_lose_context");
    if (lose) lose.loseContext();
    return renderer;
  } catch {
    return "";
  }
}

export function detectAbi(
  hints: AbiHints,
  ua: string,
  signals: AbiSignals = {}
): AbiDetection {
  const platform = String(hints.platform ?? "").trim();
  const arch = String(hints.architecture ?? "").trim();
  const bitness = String(hints.bitness ?? "").trim();
  const model = String(hints.model ?? "").trim();
  const u = String(ua ?? "");
  const gpu = String(signals.webglRenderer ?? "").trim();
  const gpuFam = gpuFamily(gpu);
  const touch = signals.maxTouchPoints ?? 0;
  const isTouchLike = touch > 0 || Boolean(signals.pointerCoarse) || Boolean(hints.mobile);
  const navPlatform = String(signals.navigatorPlatform ?? "").trim();
  const oscpu = String(signals.oscpu ?? "").trim();
  const version = androidVersion(hints, u);

  const isAndroid =
    /^android$/i.test(platform) ||
    /android/i.test(u) ||
    /android/i.test(oscpu);
  const isIos = /iphone|ipad|ipod/i.test(u) || /^ios$/i.test(platform);
  const hintsSummary = platform
    ? `Terdeteksi: ${platform} · ${arch || "arsitektur tidak dilaporkan"} · ` +
      `${bitness ? `${bitness}-bit` : "bitness tidak dilaporkan"}` +
      (model ? ` · ${model}` : "")
    : "";

  if (platform && !isAndroid) {
    return unsupported(
      "pasti",
      hintsSummary || `Terdeteksi: ${platform}`,
      `Perangkat ini ${platform}, bukan Android. Euristic adalah aplikasi Android (8.0+).`
    );
  }
  if (!isAndroid) {
    if (isIos) {
      return unsupported(
        "perkiraan",
        "Terdeteksi: iOS (dari User-Agent)",
        "Perangkat ini iOS, bukan Android. Euristic adalah aplikasi Android (8.0+)."
      );
    }
    if (/windows nt|macintosh|x11|cros/i.test(u)) {
      return unsupported(
        "perkiraan",
        "Terdeteksi: komputer desktop (dari User-Agent)",
        "Perangkat ini bukan Android. Euristic adalah aplikasi Android (8.0+) untuk HP/tablet."
      );
    }
    return unsupported(
      "tidak-diketahui",
      "Perangkat tidak bisa diidentifikasi dari browser ini",
      "Kami tidak bisa memastikan perangkat ini Android atau arsitekturnya, jadi tidak berani menebak APK yang cocok."
    );
  }

  const base =
    hintsSummary ||
    `Terdeteksi: Android${version ? ` ${version}` : ""}` + (model ? ` · ${model}` : "");
  const hintAbi = fromHints(arch, bitness);
  const uaAbi = fromUserAgent(u);
  const geckoStr = oscpu || navPlatform;
  const geckoAbi = fromPlatformString(geckoStr);
  const isArmv8lOnly = /armv8l/i.test(geckoStr) && !/aarch64|arm64/i.test(geckoStr);

  // Sinyal bertentangan antar keluarga (ARM vs x86)
  if (hintAbi && uaAbi && familyOf(hintAbi) !== familyOf(uaAbi)) {
    return unsupported(
      "tidak-diketahui",
      `${base} · sinyal bertentangan`,
      "Sinyal arsitektur dari browser ini bertentangan, jadi kami tidak berani menebak APK yang cocok."
    );
  }
  if (hintAbi && geckoAbi && familyOf(hintAbi) !== familyOf(geckoAbi)) {
    return unsupported(
      "tidak-diketahui",
      `${base} · sinyal bertentangan`,
      "Sinyal arsitektur dari browser ini bertentangan, jadi kami tidak berani menebak APK yang cocok."
    );
  }

  // 1. Client Hints (paling akurat: Chrome, Edge, Samsung Internet, Opera)
  if (hintAbi) {
    return {
      abi: hintAbi,
      supported: true,
      detected: true,
      confidence: "pasti",
      summary: `${base} → ${hintAbi}`,
      reason: "",
      note: "Terdeteksi pasti dari Client Hints perangkat ini",
    };
  }

  // 2. Firefox / Gecko navigator.oscpu & navigator.platform
  if (geckoAbi) {
    // Jika armv8l pada Android modern + GPU ARM, mayoritas HP Android 9+ memakai kernel 64-bit
    if (isArmv8lOnly && gpuFam === "arm" && (version === null || version >= 9)) {
      return {
        abi: "arm64-v8a",
        supported: true,
        detected: true,
        confidence: "perkiraan-kuat",
        summary: `${base} · ${geckoStr} · GPU ${gpu} → arm64-v8a`,
        reason: "",
        note: "Perkiraan kuat: browser 32-bit di Android modern dengan GPU ARM",
      };
    }
    return {
      abi: geckoAbi,
      supported: true,
      detected: true,
      confidence: "perkiraan",
      summary: `${base} · ${geckoStr} → ${geckoAbi}`,
      reason: "",
      note: "Perkiraan dari platform browser (Firefox/Gecko)",
    };
  }

  // 3. Token User-Agent
  if (uaAbi) {
    return {
      abi: uaAbi,
      supported: true,
      detected: true,
      confidence: "perkiraan",
      summary: `${base} · ${uaAbi} di User-Agent → ${uaAbi}`,
      reason: "",
      note: "Perkiraan dari User-Agent — browser ini menyembunyikan Client Hints arsitektur",
    };
  }

  // 4. WebGL GPU Renderer (Brave / privacy browsers)
  if (gpuFam) {
    const abi: AbiKey = gpuFam === "arm" ? "arm64-v8a" : "x86_64";
    return {
      abi,
      supported: true,
      detected: true,
      confidence: "perkiraan-kuat",
      summary: `${base} · GPU ${gpu} → ${abi}`,
      reason: "",
      note: `Perkiraan kuat dari GPU ${gpu} — browser ini menyembunyikan arsitektur prosesor`,
    };
  }

  // 5. Android modern layar sentuh (Brave Strict / DuckDuckGo / Firefox tanpa oscpu)
  if ((version === null || version >= 8) && isTouchLike) {
    return {
      abi: "arm64-v8a",
      supported: true,
      detected: true,
      confidence: "perkiraan-kuat",
      summary: `${base} · layar sentuh → arm64-v8a`,
      reason: "",
      note: "Perkiraan kuat: Android modern layar sentuh — browser ini menyembunyikan arsitektur prosesor",
    };
  }

  return unsupported(
    "tidak-diketahui",
    base,
    ""
  );
}
