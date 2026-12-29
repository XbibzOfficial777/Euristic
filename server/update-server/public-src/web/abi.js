// Deteksi ABI Android pengunjung website Euristic.
// Sumber: User-Agent Client Hints (architecture + bitness) bila ada,
// fallback pola User-Agent. Hasil: { abi, detected, note } — detected
// false berarti tebakan (default arm64-v8a, paling umum di HP kini),
// dan UI wajib melabelinya sebagai tebakan, bukan kepastian.
(function (root) {
  function fromHints(arch, bitness) {
    arch = String(arch || "").toLowerCase();
    bitness = String(bitness || "");
    if (arch === "arm" || arch === "arm64" || arch === "aarch64") {
      if (bitness === "64" || arch !== "arm") return "arm64-v8a";
      if (bitness === "32") return "armeabi-v7a";
      return null;
    }
    if (arch === "x86" || arch === "x86_64" || arch === "amd64") {
      if (bitness === "64" || arch !== "x86") return "x86_64";
      if (bitness === "32") return "x86";
      return null;
    }
    return null;
  }

  function fromUserAgent(ua) {
    ua = String(ua || "").toLowerCase();
    if (/aarch64|arm64/.test(ua)) return "arm64-v8a";
    if (/armeabi|armv7|armv8l|armhf/.test(ua)) return "armeabi-v7a";
    if (/x86_64|amd64|win64|wow64/.test(ua)) return "x86_64";
    if (/i686|i386|\bx86\b/.test(ua)) return "x86";
    return null;
  }

  function detectAbi(hints, ua) {
    hints = hints || {};
    var abi = fromHints(hints.architecture, hints.bitness) || fromUserAgent(ua);
    var isAndroid = /android/i.test(String(ua || "")) || hints.platform === "Android";
    if (abi && isAndroid) return { abi: abi, detected: true, note: "terdeteksi dari perangkat ini" };
    if (abi && !isAndroid) {
      return { abi: abi, detected: false,
        note: "perangkat ini bukan Android; berkas " + abi + " untuk perangkat Android/emulator searsitektur" };
    }
    return {
      abi: "arm64-v8a",
      detected: false,
      note: isAndroid
        ? "tidak terdeteksi pasti; tebakan arm64-v8a (paling umum di HP Android sekarang)"
        : "perangkat ini bukan Android; arm64-v8a untuk HP Android pada umumnya",
    };
  }

  root.EuristicAbi = { detectAbi: detectAbi, fromHints: fromHints, fromUserAgent: fromUserAgent };
  if (typeof module !== "undefined" && module.exports) module.exports = root.EuristicAbi;
})(typeof window !== "undefined" ? window : globalThis);
