(function () {
  'use strict';
  var $ = function (id) { return document.getElementById(id); };
  $('go').addEventListener('click', async function () {
    var t = $('src').value.trim(); if (!t) return;
    $('go').disabled = true; $('status').innerHTML = '<span class="spinner"></span> Translate ho raha hai…';
    try {
      var d = await AI.askJson('Translate the text into ' + $('to').value + ' (' + $('tone').value.toLowerCase() + ' style). Return ONLY JSON {"translation":"...","roman":"pronunciation in Roman letters if the script is not Latin, else empty"}. Text: ' + t.slice(0, 4000), { temperature: 0.2 });
      $('out').textContent = d.translation || ''; $('roman').textContent = d.roman ? ('🔤 ' + d.roman) : ''; $('result').hidden = !d.translation; $('status').textContent = '';
      try { localStorage.setItem('tr_last', JSON.stringify({ to: $('to').value })); } catch (e) {}
    } catch (e) { $('status').textContent = e.message; }
    $('go').disabled = false;
  });
  try { var l = JSON.parse(localStorage.getItem('tr_last') || 'null'); if (l && l.to) $('to').value = l.to; } catch (e) {}
  $('copy').addEventListener('click', function () { if (navigator.clipboard) navigator.clipboard.writeText($('out').textContent).then(function () { $('status').textContent = 'Copy ✓'; }, function () {}); });
})();
