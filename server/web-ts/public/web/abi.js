// Deteksi ABI multi-sinyal lintas browser — port JS dari server/web-ts/src/lib/abi.ts
// Client Hints -> navigator.oscpu/platform (Firefox/Gecko) -> UA -> GPU WebGL1/2 -> Android layar sentuh.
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
  function fromPlatformString(str) {
    var s = String(str || "").toLowerCase();
    if (!s) return null;
    if (/aarch64|arm64/.test(s)) return "arm64-v8a";
    if (/armeabi|armv7|armhf/.test(s)) return "armeabi-v7a";
    if (/armv8l/.test(s)) return "armeabi-v7a";
    if (/x86_64|amd64|win64|wow64/.test(s)) return "x86_64";
    if (/i686|i386|\bx86\b/.test(s)) return "x86";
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
  function gpuFamily(renderer) {
    var r = String(renderer || "").toLowerCase();
    if (!r || /swiftshader|llvmpipe|software/.test(r)) return null;
    if (/mali|adreno|powervr|immortalis|xclipse|tegra|videocore|vivante|apple gpu|apple m\d/.test(r)) return "arm";
    if (/intel|amd|radeon|nvidia|geforce|quadro/.test(r)) return "x86";
    return null;
  }
  function unsupported(confidence, summary, reason) {
    return { abi: null, supported: false, detected: false, confidence: confidence, summary: summary, reason: reason, note: reason };
  }
  function familyOf(abi) { return abi.indexOf("arm") === 0 ? "arm" : "x86"; }

  function detectAbi(hints, ua, signals) {
    hints = hints || {}; signals = signals || {};
    var platform = String(hints.platform || "").trim();
    var arch = String(hints.architecture || "").trim();
    var bitness = String(hints.bitness || "").trim();
    var model = String(hints.model || "").trim();
    var u = String(ua || "");
    var gpu = String(signals.webglRenderer || "").trim();
    var gpuFam = gpuFamily(gpu);
    var touch = signals.maxTouchPoints || 0;
    var isTouchLike = touch > 0 || Boolean(signals.pointerCoarse) || Boolean(hints.mobile);
    var navPlatform = String(signals.navigatorPlatform || "").trim();
    var oscpu = String(signals.oscpu || "").trim();
    var pv = parseFloat(String(hints.platformVersion || ""));
    var vm = /android[ /](\d+(?:\.\d+)?)/i.exec(u);
    var version = isFinite(pv) && pv > 0 ? pv : vm ? parseFloat(vm[1]) : null;

    var isAndroid = /^android$/i.test(platform) || /android/i.test(u) || /android/i.test(oscpu);
    var isIos = /iphone|ipad|ipod/i.test(u) || /^ios$/i.test(platform);
    var hintsSummary = platform
      ? "Terdeteksi: " + platform + " · " + (arch || "arsitektur tidak dilaporkan") +
        " · " + (bitness ? bitness + "-bit" : "bitness tidak dilaporkan") +
        (model ? " · " + model : "")
      : "";

    if (platform && !isAndroid) {
      return unsupported("pasti", hintsSummary || "Terdeteksi: " + platform,
        "Perangkat ini " + platform + ", bukan Android. Euristic adalah aplikasi Android (8.0+).");
    }
    if (!isAndroid) {
      if (isIos) return unsupported("perkiraan", "Terdeteksi: iOS (dari User-Agent)",
        "Perangkat ini iOS, bukan Android. Euristic adalah aplikasi Android (8.0+).");
      if (/windows nt|macintosh|x11|cros/i.test(u))
        return unsupported("perkiraan", "Terdeteksi: komputer desktop (dari User-Agent)",
          "Perangkat ini bukan Android. Euristic adalah aplikasi Android (8.0+) untuk HP/tablet.");
      return unsupported("tidak-diketahui", "Perangkat tidak bisa diidentifikasi dari browser ini",
        "Kami tidak bisa memastikan perangkat ini Android atau arsitekturnya, jadi tidak berani menebak APK yang cocok.");
    }

    var base = hintsSummary ||
      "Terdeteksi: Android" + (version ? " " + version : "") + (model ? " · " + model : "");
    var hintAbi = fromHints(arch, bitness);
    var uaAbi = fromUserAgent(u);
    var geckoStr = oscpu || navPlatform;
    var geckoAbi = fromPlatformString(geckoStr);
    var isArmv8lOnly = /armv8l/i.test(geckoStr) && !/aarch64|arm64/i.test(geckoStr);

    if (hintAbi && uaAbi && familyOf(hintAbi) !== familyOf(uaAbi)) {
      return unsupported("tidak-diketahui", base + " · sinyal bertentangan",
        "Sinyal arsitektur dari browser ini bertentangan, jadi kami tidak berani menebak APK yang cocok.");
    }
    if (hintAbi && geckoAbi && familyOf(hintAbi) !== familyOf(geckoAbi)) {
      return unsupported("tidak-diketahui", base + " · sinyal bertentangan",
        "Sinyal arsitektur dari browser ini bertentangan, jadi kami tidak berani menebak APK yang cocok.");
    }
    if (hintAbi) return { abi: hintAbi, supported: true, detected: true, confidence: "pasti",
      summary: base + " → " + hintAbi, reason: "",
      note: "Terdeteksi pasti dari Client Hints perangkat ini" };
    if (geckoAbi) {
      if (isArmv8lOnly && gpuFam === "arm" && (version === null || version >= 9)) {
        return { abi: "arm64-v8a", supported: true, detected: true, confidence: "perkiraan-kuat",
          summary: base + " · " + geckoStr + " · GPU " + gpu + " → arm64-v8a", reason: "",
          note: "Perkiraan kuat: browser 32-bit di Android modern dengan GPU ARM" };
      }
      return { abi: geckoAbi, supported: true, detected: true, confidence: "perkiraan",
        summary: base + " · " + geckoStr + " → " + geckoAbi, reason: "",
        note: "Perkiraan dari platform browser (Firefox/Gecko)" };
    }
    if (uaAbi) return { abi: uaAbi, supported: true, detected: true, confidence: "perkiraan",
      summary: base + " · " + uaAbi + " di User-Agent → " + uaAbi, reason: "",
      note: "Perkiraan dari User-Agent — browser ini menyembunyikan Client Hints arsitektur" };
    if (gpuFam) {
      var abi = gpuFam === "arm" ? "arm64-v8a" : "x86_64";
      return { abi: abi, supported: true, detected: true, confidence: "perkiraan-kuat",
        summary: base + " · GPU " + gpu + " → " + abi, reason: "",
        note: "Perkiraan kuat dari GPU " + gpu + " — browser ini menyembunyikan arsitektur prosesor" };
    }
    if ((version === null || version >= 8) && isTouchLike) {
      return { abi: "arm64-v8a", supported: true, detected: true, confidence: "perkiraan-kuat",
        summary: base + " · layar sentuh → arm64-v8a", reason: "",
        note: "Perkiraan kuat: Android modern layar sentuh — browser ini menyembunyikan arsitektur prosesor" };
    }
    return unsupported("tidak-diketahui", base,
      "Arsitektur prosesor Android ini tidak bisa dipastikan dari browser, jadi kami tidak berani menebak APK yang cocok.");
  }

  root.EuristicAbi = { detectAbi: detectAbi, fromHints: fromHints, fromPlatformString: fromPlatformString, fromUserAgent: fromUserAgent, gpuFamily: gpuFamily };
  if (typeof module !== "undefined" && module.exports) module.exports = root.EuristicAbi;
})(typeof window !== "undefined" ? window : globalThis);
