/*
 * LX Music Mobile UserApi v2 adapter for Android WebView.
 * Protocol and event names are ported from the uploaded
 * lx-music-mobile/android/app/src/main/assets/script/user-api-preload.js.
 * Remote scripts execute only inside a non-navigating, network-blocked WebView.
 * HTTP and cryptography go through bounded Android bridge methods.
 */
(() => {
  'use strict';
  const pending = new Map();
  const events = { request: null };
  let initialized = false;
  let requestSerial = 0;
  const EVENT_NAMES = Object.freeze({ request: 'request', inited: 'inited', updateAlert: 'updateAlert' });
  const encoder = new TextEncoder();
  const decoder = new TextDecoder();
  const hexToBytes = value => new Uint8Array((value.match(/.{1,2}/g) || []).map(x => parseInt(x, 16)));
  const b64ToBytes = value => Uint8Array.from(atob(value), c => c.charCodeAt(0));
  const bytesToBase64 = array => {
    let value = '';
    const arr = Array.from(array);
    for (let i = 0; i < arr.length; i += 4096) value += String.fromCharCode(...arr.slice(i, i + 4096));
    return btoa(value);
  };
  const from = (input, encoding) => {
    if (typeof input === 'string') {
      if (encoding === 'base64') return b64ToBytes(input);
      if (encoding === 'hex') return hexToBytes(input);
      return encoder.encode(input);
    }
    return new Uint8Array(input);
  };
  const bufToString = (buf, format) => {
    const bytes = new Uint8Array(buf);
    if (format === 'hex') return Array.from(bytes, b => b.toString(16).padStart(2, '0')).join('');
    if (format === 'base64') return bytesToBase64(bytes);
    if (format === 'binary') return bytes;
    return decoder.decode(bytes);
  };
  const utils = Object.freeze({
    buffer: Object.freeze({ from, bufToString }),
    crypto: Object.freeze({
      randomBytes(size) {
        if (!Number.isInteger(size) || size < 0 || size > 65536) throw new Error('Invalid size');
        const bytes = new Uint8Array(size); crypto.getRandomValues(bytes); return bytes;
      },
      md5(str) { return NailongJsBridge.md5(encodeURIComponent(String(str))); },
      aesEncrypt(buf, mode, key, iv) {
        return b64ToBytes(NailongJsBridge.aesEncrypt(
          bytesToBase64(from(buf)), String(mode), bytesToBase64(from(key)),
          iv == null ? '' : bytesToBase64(from(iv))));
      },
      rsaEncrypt(buf, key) {
        return b64ToBytes(NailongJsBridge.rsaEncrypt(bytesToBase64(from(buf)), String(key)));
      },
    }),
  });
  const send = (event, data) => {
    if (event === EVENT_NAMES.inited) {
      if (initialized) return Promise.reject(new Error('Script is inited'));
      initialized = true;
      // LX Mobile sends {sources} here, NOT {status: true, sources}.
      NailongJsBridge.post('inited', JSON.stringify(data || {}));
      return Promise.resolve();
    }
    if (event === EVENT_NAMES.updateAlert) return Promise.resolve();
    return Promise.reject(new Error('Unsupported event: ' + event));
  };
  const on = (event, handler) => {
    if (event !== EVENT_NAMES.request || typeof handler !== 'function') return Promise.reject(new Error('Unsupported handler'));
    events.request = handler; return Promise.resolve();
  };
  const request = (url, options, callback) => {
    if (typeof options === 'function') { callback = options; options = {}; }
    if (typeof callback !== 'function') throw new Error('HTTP request callback required');
    const key = String(Date.now()) + ':' + String(++requestSerial);
    // Admission bound mirrors the native per-slot ledger; >6 remains legal.
    if (pending.size >= 32) {
      let cancelled = false, done = false;
      Promise.resolve().then(() => {
        done = true;
        if (!cancelled) callback(new Error('HTTP_QUEUE_FULL'), null, null);
      });
      const cancel = () => { cancelled = true; };
      cancel.abort = cancel;
      Object.defineProperty(cancel, 'aborted', { get: () => cancelled || done });
      return cancel;
    }
    pending.set(key, callback);
    try {
      // Preserve exact signed path/query and normalize URL-like input.
      let target = typeof url === 'string' ? url : url && (url.href || url.url);
      if (typeof target !== 'string') throw new Error('Invalid source request URL');
      target = target.trim().replace(/^\uFEFF/, '');
      if (target.startsWith('//')) target = 'https:' + target;
      if (!/^https?:\/\//i.test(target)) throw new Error('Source request requires HTTP/HTTPS');
      const raw = JSON.stringify({ requestKey: key, url: target, options: options || {} });
      if (raw.length > 2_000_000) throw new Error('HTTP request exceeds bridge limit');
      NailongJsBridge.post('http', raw);
    } catch (error) {
      Promise.resolve().then(() => {
        if (pending.delete(key)) callback(error, null, null);
      });
    }
    // LX returns a cancellation function; also support scripts using an abort method.
    const cancel = () => { if (pending.delete(key)) NailongJsBridge.post('cancel', key); };
    cancel.abort = cancel;
    Object.defineProperty(cancel, 'aborted', { get: () => !pending.has(key) });
    return cancel;
  };
  const scriptInfo = globalThis.__nailongScriptInfo || {};
  const rawScript = typeof globalThis.__nailongRawScript === 'string' ? globalThis.__nailongRawScript : '';
  delete globalThis.__nailongScriptInfo;
  delete globalThis.__nailongRawScript;
  // Catch syntax errors in evaluated source, which do not necessarily reach window.onerror.
  globalThis.__nailongRunScript = () => {
    try { (0, eval)(rawScript); }
    catch (error) { NailongJsBridge.post('scriptError', String(error?.message || error).slice(0, 250)); }
    finally { delete globalThis.__nailongRunScript; }
  };
  Object.defineProperty(globalThis, 'lx', {
    value: Object.freeze({
      EVENT_NAMES, request, send, on, utils,
      version: '2.0.0', env: 'mobile',
      currentScriptInfo: Object.freeze({ name: scriptInfo.name || '奶龙音乐自定义源',
        version: scriptInfo.version || '1.0', description: scriptInfo.description || '',
        author: scriptInfo.author || '', homepage: scriptInfo.homepage || '', rawScript }),
    }),
    configurable: false, writable: false,
  });
  globalThis.__nailongHttpResponse = (key, payload) => {
    const cb = pending.get(key); if (!cb) return;
    pending.delete(key);
    if (payload.error) { cb(new Error(payload.error), null, null); return; }
    const response = { statusCode: payload.statusCode, statusMessage: payload.statusMessage || '',
      headers: payload.headers || {}, url: payload.url || '', failureCode: payload.failureCode || '',
      ok: typeof payload.ok === 'boolean' ? payload.ok : payload.statusCode >= 200 && payload.statusCode < 300,
      body: typeof payload.binaryBase64 === 'string'
        ? b64ToBytes(payload.binaryBase64) : payload.body };
    cb(null, response, response.body);
  };
  globalThis.__nailongMusicUrl = (key, source, info, quality) => {
    if (!events.request) {
      NailongJsBridge.post('error', JSON.stringify({ key, message: '源没有注册 request 处理器' }));
      return;
    }
    Promise.resolve().then(() => events.request.call(globalThis.lx, {
      source, action: 'musicUrl', info: { musicInfo: info, type: quality },
    })).then(url => {
      // LX Mobile accepts both HTTP and HTTPS. Never rewrite a CDN URL's
      // protocol: an HTTPS endpoint may not exist even when HTTP works.
      // Android validates the real URL and redirect policy before playback.
      if (typeof url !== 'string') throw new Error('音源没有返回有效播放地址');
      let mediaUrl = url.trim();
      if (mediaUrl.startsWith('//')) mediaUrl = 'https:' + mediaUrl;
      if (mediaUrl.length > 8192 || !/^https?:\/\//i.test(mediaUrl))
        throw new Error('音源没有返回有效的 HTTP/HTTPS 播放地址');
      NailongJsBridge.post('musicUrl', JSON.stringify({ key, url: mediaUrl }));
    }).catch(error => {
      NailongJsBridge.post('error', JSON.stringify({ key, message: String(error?.message || error).slice(0, 250) }));
    });
  };
  globalThis.addEventListener('error', event => {
    NailongJsBridge.post('scriptError', String(event.message || 'JavaScript error').slice(0, 250));
  });
  globalThis.addEventListener('unhandledrejection', event => {
    NailongJsBridge.post('scriptError', String(event.reason?.message || event.reason || 'Unhandled rejection').slice(0, 250));
  });
})();
