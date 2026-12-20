package com.example.core.web

import java.security.SecureRandom

data class DeviceProfile(
    val id: String,
    val label: String,
    val language: String,
    val languages: List<String>,
    val platform: String,
    val model: String,
    val androidVersion: String,
    val webglVendor: String,
    val webglRenderer: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val dpr: Double
)

object SpaceFingerprint {

    val profiles = listOf(
        DeviceProfile("us_pixel6", "US · Pixel 6", "en-US", listOf("en-US", "en"), "Linux armv8l", "Pixel 6", "14", "Google Inc. (ARM)", "ANGLE (ARM, Mali-G78 MP20, OpenGL ES 3.2)", 412, 915, 2.625),
        DeviceProfile("us_s22", "US · Galaxy S22", "en-US", listOf("en-US", "en"), "Linux armv8l", "SM-S901U", "14", "Qualcomm", "Adreno (TM) 730", 360, 780, 3.0),
        DeviceProfile("uk_pixel7", "UK · Pixel 7", "en-GB", listOf("en-GB", "en"), "Linux armv8l", "Pixel 7", "14", "Google Inc. (ARM)", "ANGLE (ARM, Mali-G710, OpenGL ES 3.2)", 412, 915, 2.625),
        DeviceProfile("de_a54", "DE · Galaxy A54", "de-DE", listOf("de-DE", "de", "en"), "Linux armv8l", "SM-A546B", "14", "ARM", "Mali-G68 MP5", 384, 832, 2.8125),
        DeviceProfile("fr_mi13", "FR · Xiaomi 13", "fr-FR", listOf("fr-FR", "fr", "en"), "Linux armv8l", "2211133G", "14", "Qualcomm", "Adreno (TM) 740", 393, 873, 2.75),
        DeviceProfile("jp_pixel8a", "JP · Pixel 8a", "ja-JP", listOf("ja-JP", "ja", "en"), "Linux armv8l", "Pixel 8a", "15", "Google Inc. (ARM)", "ANGLE (ARM, Mali-G715, OpenGL ES 3.2)", 412, 915, 2.625),
        DeviceProfile("in_note12", "IN · Redmi Note 12", "en-IN", listOf("en-IN", "hi-IN", "en"), "Linux armv8l", "23021RAAEG", "13", "Qualcomm", "Adreno (TM) 610", 393, 873, 2.75),
        DeviceProfile("br_a14", "BR · Galaxy A14", "pt-BR", listOf("pt-BR", "pt", "en"), "Linux armv8l", "SM-A145M", "13", "ARM", "Mali-G57 MC2", 384, 854, 2.8125)
    )

    private fun fnv1a(input: String): Long {
        var hash = 0xcbf29ce484222325UL.toLong()
        for (ch in input) {
            hash = hash xor ch.code.toLong()
            hash *= 0x100000001b3L
        }
        return hash
    }

    fun seedHash(seedHex: String, salt: String): Int {
        val raw = fnv1a("$seedHex:$salt")
        return (raw and 0x7FFFFFFFL).toInt()
    }

    fun profileForSeed(seedHex: String): DeviceProfile {
        if (seedHex.isBlank()) return profiles.first()
        val idx = seedHash(seedHex, "device") % profiles.size
        return profiles[idx]
    }

    fun pickSeedExcluding(usedSeeds: Set<String>, random: SecureRandom = SecureRandom()): String {
        val usedProfileIds = usedSeeds.map { profileForSeed(it).id }.toSet()
        repeat(48) {
            val bytes = ByteArray(16)
            random.nextBytes(bytes)
            val hex = bytes.joinToString("") { "%02x".format(it) }
            if (profileForSeed(hex).id !in usedProfileIds) return hex
        }
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun spaceUserAgent(baseUserAgent: String, seedHex: String): String {
        val profile = profileForSeed(seedHex)
        val segmentRegex = Regex("\\(Linux;\\s*Android\\s+[^;)]+;\\s*[^)]+\\)")
        val replacement = "(Linux; Android ${profile.androidVersion}; ${profile.model})"
        return if (segmentRegex.containsMatchIn(baseUserAgent)) {
            segmentRegex.replaceFirst(baseUserAgent, replacement)
        } else {
            baseUserAgent
        }
    }

    fun acceptLanguageHeader(seedHex: String): String {
        val profile = profileForSeed(seedHex)
        return profile.languages.mapIndexed { idx, lang ->
            if (idx == 0) lang
            else {
                val q = String.format(java.util.Locale.US, "%.1f", (1.0 - idx * 0.1).coerceAtLeast(0.5))
                "$lang;q=$q"
            }
        }.joinToString(",")
    }

    /**
     * Generates stealth JS for a Space.
     * Deliberately preserves system Date/Timezone to avoid breaking TOTP/OAuth/cookie/login validation.
     */
    fun buildFingerprintScript(seedHex: String, blockWebRtc: Boolean = true): String {
        val profile = profileForSeed(seedHex)
        val concurrencyChoices = intArrayOf(4, 6, 8)
        val memoryChoices = intArrayOf(3, 4, 6, 8)
        val hwConcurrency = concurrencyChoices[seedHash(seedHex, "cpu") % concurrencyChoices.size]
        val devMemory = memoryChoices[seedHash(seedHex, "mem") % memoryChoices.size]
        val noiseDelta = (seedHash(seedHex, "noise") % 3) + 1
        val langsJson = profile.languages.joinToString(",") { "\"$it\"" }

        val webRtcGuard = if (blockWebRtc) {
            """
                const blockRtc = function() {
                  throw new DOMException('WebRTC disabled in isolated space', 'NotAllowedError');
                };
                try {
                  Object.defineProperty(window, 'RTCPeerConnection', { value: blockRtc, configurable: true });
                  Object.defineProperty(window, 'webkitRTCPeerConnection', { value: blockRtc, configurable: true });
                } catch (_) {}
                if (navigator.mediaDevices && navigator.mediaDevices.enumerateDevices) {
                  const origEnum = navigator.mediaDevices.enumerateDevices.bind(navigator.mediaDevices);
                  navigator.mediaDevices.enumerateDevices = function() { return Promise.resolve([]); };
                }
            """.trimIndent()
        } else ""

        return """
            (function() {
              if (window.__CSCI_FP__) return;
              Object.defineProperty(window, '__CSCI_FP__', { value: true, configurable: false });
              try {
                const origToString = Function.prototype.toString;
                const nativeOverrides = new WeakMap();
                Function.prototype.toString = function() {
                  if (nativeOverrides.has(this)) return nativeOverrides.get(this);
                  return origToString.call(this);
                };
                const markNative = (fn, name) => {
                  nativeOverrides.set(fn, 'function ' + (name || fn.name || '') + '() { [native code] }');
                  return fn;
                };
                markNative(Function.prototype.toString, 'toString');

                const defProto = (proto, prop, val) => {
                  try {
                    const getter = markNative(function() { return val; }, 'get ' + prop);
                    Object.defineProperty(proto, prop, { get: getter, configurable: true, enumerable: true });
                  } catch (_) {}
                };

                const navProto = Object.getPrototypeOf(navigator);
                defProto(navProto, 'language', '${profile.language}');
                defProto(navProto, 'languages', Object.freeze([$langsJson]));
                defProto(navProto, 'platform', '${profile.platform}');
                defProto(navProto, 'hardwareConcurrency', $hwConcurrency);
                defProto(navProto, 'deviceMemory', $devMemory);
                defProto(navProto, 'maxTouchPoints', 5);

                const scrProto = Object.getPrototypeOf(screen);
                defProto(scrProto, 'width', ${profile.screenWidth});
                defProto(scrProto, 'height', ${profile.screenHeight});
                defProto(scrProto, 'availWidth', ${profile.screenWidth});
                defProto(scrProto, 'availHeight', ${profile.screenHeight});
                defProto(window, 'devicePixelRatio', ${profile.dpr});

                if (navigator.userAgentData) {
                  const origUAD = navigator.userAgentData;
                  const spoofUAD = {
                    brands: origUAD.brands || [{ brand: 'Chromium', version: '131' }],
                    mobile: true,
                    platform: 'Android',
                    getHighEntropyValues: markNative(async function(hints) {
                      const base = origUAD.getHighEntropyValues ? await origUAD.getHighEntropyValues(hints) : {};
                      return Object.assign({}, base, {
                        model: '${profile.model}',
                        platform: 'Android',
                        platformVersion: '${profile.androidVersion}.0.0',
                        mobile: true
                      });
                    }, 'getHighEntropyValues')
                  };
                  defProto(navProto, 'userAgentData', spoofUAD);
                }

                // Subtle LSB deterministic noise (preserves solid blocks while varying canvas hashes)
                const applySubtleNoise = (data, w, h) => {
                  if (!data || w * h > 65536 || w * h < 16) return;
                  const step = Math.max(4, Math.floor(data.length / 64));
                  for (let i = 0; i < data.length; i += step) {
                    const v = data[i];
                    if (v > 2 && v < 253) {
                      data[i] = v + (($noiseDelta % 2 === 0) ? 1 : -1);
                    }
                  }
                };
                if (window.CanvasRenderingContext2D) {
                  const origGetImageData = CanvasRenderingContext2D.prototype.getImageData;
                  CanvasRenderingContext2D.prototype.getImageData = markNative(function(sx, sy, sw, sh) {
                    const img = origGetImageData.apply(this, arguments);
                    applySubtleNoise(img.data, sw, sh);
                    return img;
                  }, 'getImageData');
                }
                if (window.HTMLCanvasElement) {
                  const origToDataURL = HTMLCanvasElement.prototype.toDataURL;
                  HTMLCanvasElement.prototype.toDataURL = markNative(function() {
                    try {
                      if (this.width * this.height <= 65536) {
                        const ctx = this.getContext('2d');
                        if (ctx) {
                          const img = ctx.getImageData(0, 0, this.width, this.height);
                          ctx.putImageData(img, 0, 0);
                        }
                      }
                    } catch (_) {}
                    return origToDataURL.apply(this, arguments);
                  }, 'toDataURL');
                }

                const patchWebGL = (Ctx) => {
                  if (!Ctx) return;
                  const origGetParam = Ctx.prototype.getParameter;
                  Ctx.prototype.getParameter = markNative(function(p) {
                    if (p === 37445) return '${profile.webglVendor}';
                    if (p === 37446) return '${profile.webglRenderer}';
                    return origGetParam.apply(this, arguments);
                  }, 'getParameter');
                };
                patchWebGL(window.WebGLRenderingContext);
                patchWebGL(window.WebGL2RenderingContext);

                if (window.AnalyserNode) {
                  const origFreq = AnalyserNode.prototype.getFloatFrequencyData;
                  AnalyserNode.prototype.getFloatFrequencyData = markNative(function(arr) {
                    origFreq.apply(this, arguments);
                    if (arr && arr.length > 0) arr[0] += ($noiseDelta * 0.00005);
                  }, 'getFloatFrequencyData');
                }

                $webRtcGuard
              } catch (_) {}
            })();
        """.trimIndent()
    }
}
