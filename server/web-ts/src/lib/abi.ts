export type AbiKey = "arm64-v8a" | "armeabi-v7a" | "x86_64" | "x86";

export interface AbiHints {
  architecture?: string;
  bitness?: string;
  platform?: string;
}

export interface AbiDetection {
  abi: AbiKey;
  detected: boolean;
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
  if (/x86_64|amd64|win64|wow64/.test(u)) return "x86_64";
  if (/i686|i386|\bx86\b/.test(u)) return "x86";
  return null;
}

export function detectAbi(hints: AbiHints, ua: string): AbiDetection {
  const abi = fromHints(hints.architecture, hints.bitness) ?? fromUserAgent(ua);
  const isAndroid = /android/i.test(ua) || hints.platform === "Android";
  if (abi && isAndroid) {
    return { abi, detected: true, note: "Terdeteksi dari perangkat ini" };
  }
  if (abi && !isAndroid) {
    return {
      abi,
      detected: false,
      note: `Perangkat non-Android · pilih ${abi} untuk emulator/perangkat searsitektur`,
    };
  }
  return {
    abi: "arm64-v8a",
    detected: false,
    note: isAndroid
      ? "Tebakan arm64-v8a (paling umum di HP Android)"
      : "Perangkat non-Android · default arm64-v8a",
  };
}
