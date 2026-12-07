(function () {
  'use strict';
  var $ = function (id) { return document.getElementById(id); };
  var style = '';
  document.querySelectorAll('#styles .chip').forEach(function (c) { c.addEventListener('click', function () { document.querySelectorAll('#styles .chip').forEach(function (x) { x.classList.remove('on'); }); c.classList.add('on'); style = c.getAttribute('data-s'); }); });
  function url(p) { return 'https://image.pollinations.ai/prompt/' + encodeURIComponent(p.slice(0, 800)) + '?width=1024&height=1024&nologo=true&safe=true&seed=' + Math.floor(Math.random() * 999999); }
  $('make').addEventListener('click', function () {
    var p = $('prompt').value.trim(); if (!p) return; if (style) p += ', ' + style;
    var u = url(p), img = $('img');
    $('status').innerHTML = '<span class="spinner"></span> Image ban rahi hai (20–60 sec)…'; $('make').disabled = true;
    img.onload = function () { $('status').textContent = '✓ Ready'; $('result').hidden = false; $('make').disabled = false; };
    img.onerror = function () { $('status').textContent = 'Server busy hai, thodi der baad try karo.'; $('make').disabled = false; };
    img.src = u; $('open').href = u;
  });
  $('better').addEventListener('click', async function () {
    var p = $('prompt').value.trim(); if (!p) return;
    $('better').disabled = true; $('status').innerHTML = '<span class="spinner"></span> Prompt sudhar rahi hoon…';
    try { var t = await AI.ask('Rewrite this into one vivid, detailed English image-generation prompt (max 60 words, no quotes, no text in the image): ' + p, { temperature: 0.8, maxTokens: 200 });
      $('prompt').value = t.replace(/^["']|["']$/g, '').trim(); $('status').textContent = '✓ Prompt ready — ab "Image banao" dabao'; }
    catch (e) { $('status').textContent = e.message; }
    $('better').disabled = false;
  });
})();
