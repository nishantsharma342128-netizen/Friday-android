(function () {
  'use strict';
  var $ = function (id) { return document.getElementById(id); };
  function card(title, text) {
    var c = document.createElement('section'); c.className = 'card';
    var h = document.createElement('div'); h.className = 'row'; var s = document.createElement('strong'); s.textContent = title; s.style.flex = '1';
    var b = document.createElement('button'); b.type = 'button'; b.className = 'ghost'; b.textContent = '📋 Copy'; b.style.flex = '0 0 auto';
    b.addEventListener('click', function () { if (navigator.clipboard) navigator.clipboard.writeText(text).then(function () { b.textContent = '✓ Copied'; }, function () {}); });
    h.appendChild(s); h.appendChild(b); c.appendChild(h);
    var p = document.createElement('div'); p.className = 'out'; p.textContent = text; c.appendChild(p); return c;
  }
  $('go').addEventListener('click', async function () {
    var topic = $('topic').value.trim(); if (!topic) return;
    $('go').disabled = true; $('status').innerHTML = '<span class="spinner"></span> Likh rahi hoon…';
    try {
      var d = await AI.askJson('Write 3 ' + $('tone').value.toLowerCase() + ' ' + $('platform').value + ' captions in ENGLISH for: "' + topic + '". Each starts with a strong hook line and ends with a call to action. Also give 15 relevant hashtags split into broad, niche and micro. Return ONLY JSON: {"captions":["..."],"hashtags":{"broad":["#..."],"niche":["#..."],"micro":["#..."]}}');
      var box = $('results'); box.innerHTML = '';
      (d.captions || []).slice(0, 3).forEach(function (c, k) { box.appendChild(card('Caption ' + (k + 1), String(c))); });
      var h = d.hashtags || {}; ['broad', 'niche', 'micro'].forEach(function (k) { if (Array.isArray(h[k]) && h[k].length) box.appendChild(card('Hashtags · ' + k, h[k].join(' '))); });
      $('status').textContent = box.children.length ? '' : 'Kuch nahi mila, dobara try karo.';
    } catch (e) { $('status').textContent = e.message; }
    $('go').disabled = false;
  });
})();
