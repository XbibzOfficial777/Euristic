// Deteksi ABI device pengunjung website Euristic — beneran, bukan tebakan.
// Port JS dari server/web-ts/src/lib/abi.ts (jaga keduanya sinkron).
// Sumber utama: Client Hints high-entropy (architecture, bitness,
// platform, platformVersion, model). Fallback User-Agent hanya bila
// Client Hints tidak tersedia, dilabeli "perkiraan". Arsitektur tidak
// bisa dipastikan -> supported=false, UI tampilkan fallback maaf +
// unduh manual, tidak boleh mengklaim cocok.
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
    if (/x86_64|amd64/.test(ua)) return "x86_64";
    if (/i686|i386|\bx86\b/.test(ua)) return "x86";
    return null;
  }

  function unsupported(confidence, summary, reason) {
    return { abi: null, supported: false, detected: false,
      confidence: confidence, summary: summary, reason: reason, note: reason };
  }

  function detectAbi(hints, ua) {
    hints = hints || {};
    var platform = String(hints.platform || "").trim();
    var arch = String(hints.architecture || "").trim();
    var bitness = String(hints.bitness || "").trim();
    var model = String(hints.model || "").trim();
    var u = String(ua || "");

    if ((platform || arch || bitness) && platform) {
      var summary = "Terdeteksi: " + platform + " · " +
        (arch || "arsitektur tidak dilaporkan") + " · " +
        (bitness ? bitness + "-bit" : "bitness tidak dilaporkan") +
        (model ? " · " + model : "");
      if (/^android$/i.test(platform)) {
        var abi = fromHints(arch, bitness);
        if (abi) {
          return { abi: abi, supported: true, detected: true,
            confidence: "pasti", summary: summary + " → " + abi, reason: "",
            note: "Terdeteksi pasti dari Client Hints perangkat ini" };
        }
        return unsupported("tidak-diketahui", summary,
          "Arsitektur prosesor Android ini tidak bisa dipastikan dari browser, jadi kami tidak berani menebak APK yang cocok.");
      }
      return unsupported("pasti", summary,
        "Perangkat ini " + platform + ", bukan Android. Euristic adalah aplikasi Android (8.0+).");
    }

    var isAndroid = /android/i.test(u);
    var isIos = /iphone|ipad|ipod/i.test(u);
    var isDesktop = /windows nt|macintosh|x11|cros/i.test(u) && !isAndroid;

    if (isIos) {
      return unsupported("perkiraan",
        "Terdeteksi: iOS (dari User-Agent, Client Hints tidak tersedia)",
        "Perangkat ini iOS, bukan Android. Euristic adalah aplikasi Android (8.0+).");
    }
    if (isAndroid) {
      var uaAbi = fromUserAgent(u);
      if (uaAbi) {
        return { abi: uaAbi, supported: true, detected: false,
          confidence: "perkiraan",
          summary: "Terdeteksi: Android · " + uaAbi +
            " (perkiraan dari User-Agent, Client Hints tidak tersedia)",
          reason: "",
          note: "Perkiraan dari User-Agent — browser ini tidak menyediakan Client Hints" };
      }
      return unsupported("tidak-diketahui",
        "Terdeteksi: Android, arsitektur tidak dilaporkan browser",
        "Arsitektur prosesor Android ini tidak bisa dipastikan dari browser, jadi kami tidak berani menebak APK yang cocok.");
    }
    if (isDesktop) {
      return unsupported("perkiraan",
        "Terdeteksi: komputer desktop (dari User-Agent, Client Hints tidak tersedia)",
        "Perangkat ini bukan Android. Euristic adalah aplikasi Android (8.0+) untuk HP/tablet.");
    }
    return unsupported("tidak-diketahui",
      "Perangkat tidak bisa diidentifikasi dari browser ini",
      "Kami tidak bisa memastikan perangkat ini Android atau arsitekturnya, jadi tidak berani menebak APK yang cocok.");
  }

  root.EuristicAbi = { detectAbi: detectAbi, fromHints: fromHints, fromUserAgent: fromUserAgent };
  if (typeof module !== "undefined" && module.exports) module.exports = root.EuristicAbi;
})(typeof window !== "undefined" ? window : globalThis);
