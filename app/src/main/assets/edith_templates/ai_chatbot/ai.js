/* JARVIS ISHA · AI helper (Gemini REST from the page).
   The API key is the END USER's own: they paste it once (🔑) and it stays in THIS browser's localStorage.
   Never hard-code a key in this file. Inside the JARVIS preview a safe bridge answers instead (no key in the page). */
(function () {
  'use strict';
  var KEY_STORE = 'gemini_key';
  var MODELS = ['gemini-flash-latest', 'gemini-flash-lite-latest', 'gemini-3.1-flash-lite'];
  var pending = {}, seq = 0;
  function bridge() { return (window.JarvisAI && typeof window.JarvisAI.ask === 'function') ? window.JarvisAI : null; }
  window.__jarvisAiDone = function (id, ok, text, code) {
    var p = pending[id]; if (!p) return; delete pending[id];
    if (ok) p.res(text); else { var e = new Error(text || 'AI error'); e.status = code || 0; p.rej(e); }
  };
  function viaBridge(model, body) {
    return new Promise(function (res, rej) {
      var id = 'r' + (++seq); pending[id] = { res: res, rej: rej };
      try { bridge().ask(id, model, JSON.stringify(body)); } catch (e) { delete pending[id]; rej(e); }
    });
  }
  function errMsg(code, t) {
    if (code === 400 && /API key/i.test(t)) return 'API key galat hai — 🔑 dabake sahi key daalo.';
    if (code === 401 || code === 403) return 'API key galat ya band hai — 🔑 dabake nayi key daalo.';
    if (code === 429) return 'Free limit abhi khatam / busy hai. Thodi der baad try karo.';
    return 'AI se jawab nahi aaya (' + code + '). Net check karke dobara try karo.';
  }
  function viaFetch(model, body, key) {
    return fetch('https://generativelanguage.googleapis.com/v1beta/models/' + model + ':generateContent', {
      method: 'POST', headers: { 'Content-Type': 'application/json', 'x-goog-api-key': key }, body: JSON.stringify(body)
    }).then(function (r) { return r.text().then(function (t) { if (!r.ok) { var e = new Error(errMsg(r.status, t)); e.status = r.status; throw e; } return t; }); });
  }
  function textOf(raw) {
    var j = JSON.parse(raw); var c = (j.candidates || [])[0] || {}; var parts = (c.content || {}).parts || [];
    return parts.map(function (x) { return x.text || ''; }).join('').trim();
  }
  var AI = {
    previewMode: function () { return !!bridge(); },
    getKey: function () { try { return localStorage.getItem(KEY_STORE) || ''; } catch (e) { return ''; } },
    setKey: function (k) { k = (k || '').trim(); try { if (k) localStorage.setItem(KEY_STORE, k); else localStorage.removeItem(KEY_STORE); } catch (e) {} AI.refreshBadge(); },
    ready: function () { return AI.previewMode() || !!AI.getKey(); },
    ask: async function (prompt, opts) {
      opts = opts || {};
      if (!AI.ready()) { AI.openKey(); throw new Error('Pehle apni free Gemini API key daalo (🔑).'); }
      var body = { contents: (opts.history || []).concat([{ role: 'user', parts: [{ text: String(prompt) }] }]),
        generationConfig: { temperature: opts.temperature == null ? 0.7 : opts.temperature, maxOutputTokens: opts.maxTokens || 1024 } };
      if (opts.system) body.system_instruction = { parts: [{ text: opts.system }] };
      if (opts.json) body.generationConfig.responseMimeType = 'application/json';
      var last = null;
      for (var i = 0; i < MODELS.length; i++) {
        try {
          var raw = AI.previewMode() ? await viaBridge(MODELS[i], body) : await viaFetch(MODELS[i], body, AI.getKey());
          var t = textOf(raw); if (t) return t; last = new Error('AI ka jawab khaali aaya.');
        } catch (e) { last = e; if (e.status && e.status !== 429 && e.status !== 404 && e.status < 500) break; }
      }
      throw last || new Error('AI se jawab nahi aaya.');
    },
    askJson: async function (prompt, opts) {
      var t = await AI.ask(prompt, Object.assign({ json: true, temperature: 0.5 }, opts || {}));
      t = t.replace(/^```(?:json)?/i, '').replace(/```$/, '').trim();
      return JSON.parse(t);
    },
    refreshBadge: function () {
      var b = document.getElementById('aiKeyBtn'); if (!b) return;
      b.textContent = AI.previewMode() ? '🔑 Preview' : (AI.getKey() ? '🔑 Key ✓' : '🔑 Key daalo');
      b.classList.toggle('ok', AI.ready());
    },
    openKey: function () {
      var m = document.getElementById('aiKeyModal'); if (!m) return;
      var inp = document.getElementById('aiKeyInput'); if (inp) inp.value = AI.getKey();
      var note = document.getElementById('aiKeyNote');
      if (note) note.textContent = AI.previewMode() ? 'Abhi JARVIS preview chal raha hai — yahan app JARVIS ki safe bridge se chalti hai. Share karne pe har user apni key daalega.' : 'Key sirf isi browser/phone mein save hogi. Free key: aistudio.google.com/apikey';
      m.hidden = false;
    }
  };
  function mountKeyUi() {
    var host = document.getElementById('aiKeySlot') || document.body;
    var btn = document.createElement('button'); btn.id = 'aiKeyBtn'; btn.type = 'button'; btn.className = 'ai-key-btn'; btn.addEventListener('click', AI.openKey);
    host.appendChild(btn);
    var m = document.createElement('div'); m.id = 'aiKeyModal'; m.className = 'ai-modal'; m.hidden = true;
    m.innerHTML = '<div class="ai-modal-card"><h3>🔑 Gemini API key</h3><p id="aiKeyNote"></p>' +
      '<input id="aiKeyInput" type="password" autocomplete="off" placeholder="AIza... (apni free key)">' +
      '<div class="ai-modal-row"><button type="button" id="aiKeyClear" class="ghost">Hatao</button><button type="button" id="aiKeyClose" class="ghost">Band</button><button type="button" id="aiKeySave">Save</button></div>' +
      '<a href="https://aistudio.google.com/apikey" target="_blank" rel="noopener">Free key yahan se lo ↗</a></div>';
    document.body.appendChild(m);
    document.getElementById('aiKeySave').addEventListener('click', function () { AI.setKey(document.getElementById('aiKeyInput').value); m.hidden = true; });
    document.getElementById('aiKeyClear').addEventListener('click', function () { AI.setKey(''); document.getElementById('aiKeyInput').value = ''; });
    document.getElementById('aiKeyClose').addEventListener('click', function () { m.hidden = true; });
    AI.refreshBadge();
  }
  window.AI = AI;
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', mountKeyUi); else mountKeyUi();
})();
