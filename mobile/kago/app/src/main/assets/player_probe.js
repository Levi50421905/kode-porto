// Melaporkan cara halaman memutar media. Hanya mengamati: nilai kembali dan perilaku asli tetap.
(function () {
  if (window.__kagoProbe || !window.kagoBridge) return;
  window.__kagoProbe = true;

  var MANIFEST = /mpegurl|dash\+xml/i;

  function send(event) {
    try { kagoBridge.postMessage(JSON.stringify(event)); } catch (e) { /* halaman sedang ditutup */ }
  }

  function isMediaSource(object) {
    return [window.MediaSource, window.ManagedMediaSource].some(function (type) {
      return type && object instanceof type;
    });
  }

  // 1. Elemen <video>/<audio>. Event media tidak bubbling, tetapi fase capture tetap melihatnya.
  function reportElement(event) {
    var element = event.target;
    if (!(element instanceof HTMLMediaElement)) return;
    var src = element.currentSrc || element.src;
    if (!src) return;
    var source = Array.prototype.find.call(element.querySelectorAll('source'), function (item) {
      return item.src === src;
    });
    send({
      type: 'element',
      tag: element.localName,
      url: src,
      mime: (source && source.type) || '',
      seconds: isFinite(element.duration) ? Math.round(element.duration) : 0,
      height: element.videoHeight || 0
    });
  }
  document.addEventListener('loadstart', reportElement, true);
  document.addEventListener('loadedmetadata', reportElement, true);

  // 2. Media terenkripsi (EME).
  document.addEventListener('encrypted', function () { send({ type: 'encrypted' }); }, true);

  // 3. Blob URL dan MediaSource.
  var createObjectURL = URL.createObjectURL;
  URL.createObjectURL = function (object) {
    var url = createObjectURL.apply(this, arguments);
    if (isMediaSource(object)) {
      send({ type: 'media-source' });
    } else if (object && /^(video|audio)\//.test(object.type || '')) {
      send({ type: 'blob-file', mime: object.type });
    }
    return url;
  };
  [window.MediaSource, window.ManagedMediaSource].forEach(function (type) {
    if (!type || !type.prototype.addSourceBuffer) return;
    var addSourceBuffer = type.prototype.addSourceBuffer;
    type.prototype.addSourceBuffer = function (mime) {
      send({ type: 'source-buffer', mime: String(mime) });
      return addSourceBuffer.apply(this, arguments);
    };
  });

  // 4. Content-Type manifest, untuk playlist yang URL-nya tanpa ekstensi.
  function reportResponse(url, mime) {
    if (url && mime && MANIFEST.test(mime)) send({ type: 'manifest', url: url, mime: mime });
  }
  var open = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function () {
    this.addEventListener('load', function () {
      reportResponse(this.responseURL, this.getResponseHeader('content-type'));
    });
    return open.apply(this, arguments);
  };
  if (window.fetch) {
    var fetch = window.fetch;
    window.fetch = function () {
      var promise = fetch.apply(this, arguments);
      promise.then(function (response) {
        reportResponse(response.url, response.headers.get('content-type'));
      }, function () { /* kegagalan ditangani halaman */ });
      return promise;
    };
  }
})();
