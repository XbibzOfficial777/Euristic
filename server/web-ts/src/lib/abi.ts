// Deteksi ABI device pengunjung website Euristic — beneran, bukan tebakan.
//
// Sumber utama: User-Agent Client Hints high-entropy
// (navigator.userAgentData.getHighEntropyValues: architecture, bitness,
// platform, platformVersion, model). Fallback pola User-Agent HANYA bila
// Client Hints tidak tersedia, dan hasilnya dilabeli "perkiraan".
// Bila arsitektur tidak bisa dipastikan, supported=false dan UI wajib
// menampilkan fallback "Maaf, Euristic belum bisa di device anda" +
// unduh manual — tidak boleh mengklaim cocok.

export type AbiKey = "arm64-v8a" | "armeabi-v7a" | "x86_64" | "x86";

export interface AbiHints {
  architecture?: string;
  bitness?: string;
  platform?: string;
  platformVersion?: string;
  model?: string;
}

export type AbiConfidence = "pasti" | "perkiraan" | "tidak-diketahui";

export interface AbiDetection {
  /** ABI hasil deteksi; null bila tidak bisa dipastikan. */
  abi: AbiKey | null;
  /** true hanya bila Android + ABI terpetakan dari sumber nyata. */
  supported: boolean;
  detected: boolean;
  confidence: AbiConfidence;
  /** Ringkasan hasil deteksi nyata untuk ditampilkan di UI. */
  summary: string;
  /** Alasan singkat bila tidak didukung ("" bila didukung). */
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

export function fromUserAgent(ua: string): AbiKey | null {
  const u = ua.toLowerCase();
  if (/aarch64|arm64/.test(u)) return "arm64-v8a";
  if (/armeabi|armv7|armv8l|armhf/.test(u)) return "armeabi-v7a";
  if (/x86_64|amd64/.test(u)) return "x86_64";
  if (/i686|i386|\bx86\b/.test(u)) return "x86";
  return null;
}

function unsupported(
  confidence: AbiConfidence,
  summary: string,
  reason: string,
): AbiDetection {
  return {
    abi: null,
    supported: false,
    detected: false,
    confidence,
    summary,
    reason,
    note: reason,
  };
}

export function detectAbi(hints: AbiHints, ua: string): AbiDetection {
  const platform = String(hints.platform ?? "").trim();
  const arch = String(hints.architecture ?? "").trim();
  const bitness = String(hints.bitness ?? "").trim();
  const model = String(hints.model ?? "").trim();
  const hasHints = Boolean(platform || arch || bitness);
  const u = String(ua ?? "");

  if (hasHints && platform) {
    const bits = bitness ? `${bitness}-bit` : "bitness tidak dilaporkan";
    const summary =
      `Terdeteksi: ${platform} · ` +
      `${arch || "arsitektur tidak dilaporkan"} · ${bits}` +
      (model ? ` · ${model}` : "");
    if (/^android$/i.test(platform)) {
      const abi = fromHints(arch, bitness);
      if (abi) {
        return {
          abi,
          supported: true,
          detected: true,
          confidence: "pasti",
          summary: `${summary} → ${abi}`,
          reason: "",
          note: "Terdeteksi pasti dari Client Hints perangkat ini",
        };
      }
      return unsupported(
        "tidak-diketahui",
        summary,
        "Arsitektur prosesor Android ini tidak bisa dipastikan dari browser, jadi kami tidak berani menebak APK yang cocok.",
      );
    }
    return unsupported(
      "pasti",
      summary,
      `Perangkat ini ${platform}, bukan Android. Euristic adalah aplikasi Android (8.0+).`,
    );
  }

  // Fallback User-Agent (Client Hints tidak tersedia) — label perkiraan.
  const isAndroid = /android/i.test(u);
  const isIos = /iphone|ipad|ipod/i.test(u);
  const isDesktop = /windows nt|macintosh|x11|cros/i.test(u) && !isAndroid;

  if (isIos) {
    return unsupported(
      "perkiraan",
      "Terdeteksi: iOS (dari User-Agent, Client Hints tidak tersedia)",
      "Perangkat ini iOS, bukan Android. Euristic adalah aplikasi Android (8.0+).",
    );
  }
  if (isAndroid) {
    const abi = fromUserAgent(u);
    if (abi) {
      return {
        abi,
        supported: true,
        detected: false,
        confidence: "perkiraan",
        summary: `Terdeteksi: Android · ${abi} (perkiraan dari User-Agent, Client Hints tidak tersedia)`,
        reason: "",
        note: "Perkiraan dari User-Agent — browser ini tidak menyediakan Client Hints",
      };
    }
    return unsupported(
      "tidak-diketahui",
      "Terdeteksi: Android, arsitektur tidak dilaporkan browser",
      "Arsitektur prosesor Android ini tidak bisa dipastikan dari browser, jadi kami tidak berani menebak APK yang cocok.",
    );
  }
  if (isDesktop) {
    return unsupported(
      "perkiraan",
      "Terdeteksi: komputer desktop (dari User-Agent, Client Hints tidak tersedia)",
      "Perangkat ini bukan Android. Euristic adalah aplikasi Android (8.0+) untuk HP/tablet.",
    );
  }
  return unsupported(
    "tidak-diketahui",
    "Perangkat tidak bisa diidentifikasi dari browser ini",
    "Kami tidak bisa memastikan perangkat ini Android atau arsitekturnya, jadi tidak berani menebak APK yang cocok.",
  );
}
