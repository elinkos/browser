package com.example.core.web

/**
 * Lightweight document-start polyfills for older system WebViews (e.g., Huawei WebView 114).
 * Each polyfill is strictly guarded with `if (!...)` so newer WebViews pay zero overhead.
 */
object WebCompatPolyfills {

    val DOCUMENT_START_POLYFILL_JS: String = """
        (function(){
          try {
            // ES2024 Promise.withResolvers (fixes GitHub React 18/19 hydration on Chromium < 119!)
            if (typeof Promise !== 'undefined' && typeof Promise.withResolvers !== 'function') {
              Promise.withResolvers = function() {
                var resolve, reject;
                var promise = new Promise(function(res, rej) {
                  resolve = res;
                  reject = rej;
                });
                return { promise: promise, resolve: resolve, reject: reject };
              };
            }

            // ES2025 Promise.try (Chromium < 128)
            if (typeof Promise !== 'undefined' && typeof Promise.try !== 'function') {
              Promise.try = function(fn) {
                var args = Array.prototype.slice.call(arguments, 1);
                return new Promise(function(resolve) {
                  resolve(fn.apply(undefined, args));
                });
              };
            }

            // ES2024 Object.groupBy (Chromium < 117)
            if (typeof Object.groupBy !== 'function') {
              Object.groupBy = function(items, callbackFn) {
                var out = Object.create(null);
                var i = 0;
                for (var item of items) {
                  var key = callbackFn(item, i++);
                  if (!Object.prototype.hasOwnProperty.call(out, key)) out[key] = [];
                  out[key].push(item);
                }
                return out;
              };
            }

            // ES2024 Map.groupBy (Chromium < 117)
            if (typeof Map !== 'undefined' && typeof Map.groupBy !== 'function') {
              Map.groupBy = function(items, callbackFn) {
                var out = new Map();
                var i = 0;
                for (var item of items) {
                  var key = callbackFn(item, i++);
                  var list = out.get(key);
                  if (!list) { list = []; out.set(key, list); }
                  list.push(item);
                }
                return out;
              };
            }

            // ES2023 Array.prototype.toSorted / toReversed / toSpliced / with
            if (typeof Array.prototype.toSorted !== 'function') {
              Array.prototype.toSorted = function(compareFn) {
                return this.slice().sort(compareFn);
              };
            }
            if (typeof Array.prototype.toReversed !== 'function') {
              Array.prototype.toReversed = function() {
                return this.slice().reverse();
              };
            }
            if (typeof Array.prototype.toSpliced !== 'function') {
              Array.prototype.toSpliced = function() {
                var copy = this.slice();
                Array.prototype.splice.apply(copy, arguments);
                return copy;
              };
            }
            if (typeof Array.prototype.with !== 'function') {
              Array.prototype.with = function(index, value) {
                var copy = this.slice();
                var idx = index < 0 ? copy.length + index : index;
                if (idx < 0 || idx >= copy.length) throw new RangeError('Invalid index');
                copy[idx] = value;
                return copy;
              };
            }

            // ES2025 Set methods (Chromium < 122)
            if (typeof Set !== 'undefined') {
              if (typeof Set.prototype.union !== 'function') {
                Set.prototype.union = function(other) {
                  var out = new Set(this);
                  other.forEach(function(v) { out.add(v); });
                  return out;
                };
              }
              if (typeof Set.prototype.intersection !== 'function') {
                Set.prototype.intersection = function(other) {
                  var out = new Set();
                  this.forEach(function(v) { if (other.has(v)) out.add(v); });
                  return out;
                };
              }
              if (typeof Set.prototype.difference !== 'function') {
                Set.prototype.difference = function(other) {
                  var out = new Set(this);
                  other.forEach(function(v) { out.delete(v); });
                  return out;
                };
              }
              if (typeof Set.prototype.isSubsetOf !== 'function') {
                Set.prototype.isSubsetOf = function(other) {
                  for (var v of this) { if (!other.has(v)) return false; }
                  return true;
                };
              }
              if (typeof Set.prototype.isSupersetOf !== 'function') {
                Set.prototype.isSupersetOf = function(other) {
                  for (var v of other) { if (!this.has(v)) return false; }
                  return true;
                };
              }
            }

            // ES2024 String.prototype.isWellFormed / toWellFormed
            if (typeof String.prototype.isWellFormed !== 'function') {
              String.prototype.isWellFormed = function() {
                return !/[\uD800-\uDBFF](?![\uDC00-\uDFFF])|(?:[^\uD800-\uDBFF]|^)[\uDC00-\uDFFF]/.test(String(this));
              };
            }
            if (typeof String.prototype.toWellFormed !== 'function') {
              String.prototype.toWellFormed = function() {
                return String(this).replace(/[\uD800-\uDBFF](?![\uDC00-\uDFFF])|(?:[^\uD800-\uDBFF]|^)[\uDC00-\uDFFF]/g, '\uFFFD');
              };
            }

            // AbortSignal.any (Chromium < 116)
            if (typeof AbortSignal !== 'undefined' && typeof AbortSignal.any !== 'function') {
              AbortSignal.any = function(signals) {
                var ctrl = new AbortController();
                var arr = Array.from(signals);
                for (var i = 0; i < arr.length; i++) {
                  if (arr[i].aborted) { ctrl.abort(arr[i].reason); break; }
                  arr[i].addEventListener('abort', function(ev) {
                    if (!ctrl.signal.aborted) ctrl.abort(ev.target.reason);
                  }, { once: true });
                }
                return ctrl.signal;
              };
            }
          } catch (_) {}
        })();
    """.trimIndent()
}
