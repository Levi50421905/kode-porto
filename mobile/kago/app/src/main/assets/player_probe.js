// Melaporkan cara halaman memutar media. Hanya mengamati: perilaku asli tidak diubah.
(function () {
  if (window.__kagoProbe || !window.kagoBridge) return;
  window.__kagoProbe = true;

  function send(event) {
    try { kagoBridge.postMessage(JSON.stringify(event)); } catch (e) { /* halaman sedang ditutup */ }
  }

  function isMediaSource(object) {
    return [window.MediaSource, window.ManagedMediaSource].some(function (type) {
      return type && object instanceof type;
    });
  }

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

  document.addEventListener('encrypted', function () { send({ type: 'encrypted' }); }, true);
})();
