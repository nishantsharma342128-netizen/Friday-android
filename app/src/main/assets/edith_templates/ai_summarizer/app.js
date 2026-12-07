(function () {
  'use strict';
  var notes = document.getElementById('notes'), out = document.getElementById('out'), result = document.getElementById('result'), status = document.getElementById('status');
  var count = document.getElementById('count'), go = document.getElementById('go'), mode = 'bullets';
  try { notes.value = localStorage.getItem('sum_notes') || ''; } catch (e) {}
  function upd() { var n = notes.value.trim() ? notes.value.trim().split(/\s+/).length : 0; count.textContent = n + ' words'; try { localStorage.setItem('sum_notes', notes.value); } catch (e) {} }
  notes.addEventListener('input', upd); upd();
  document.querySelectorAll('#modes .chip').forEach(function (c) { c.addEventListener('click', function () { document.querySelectorAll('#modes .chip').forEach(function (x) { x.classList.remove('on'); }); c.classList.add('on'); mode = c.getAttribute('data-mode'); }); });
  var asks = { bullets: 'Summarize these notes as 5-8 clear bullet points in simple language.', short: 'Summarize these notes in exactly 3 short lines.', exam: 'Make exam revision notes: key points, important terms with one-line meanings, and 3 likely exam questions with short answers.' };
  go.addEventListener('click', async function () {
    var t = notes.value.trim(); if (t.length < 40) { status.textContent = 'Thoda zyada text paste karo (kam se kam 2-3 lines).'; return; }
    go.disabled = true; status.innerHTML = '<span class="spinner"></span> Summary ban rahi hai…';
    try { var s = await AI.ask(asks[mode] + ' Use the same language as the notes (Hinglish stays Hinglish). No markdown tables.\n\nNOTES:\n' + t.slice(0, 15000), { temperature: 0.3 });
      out.textContent = s.replace(/\*\*/g, ''); result.hidden = false; status.textContent = ''; }
    catch (e) { status.textContent = e.message; }
    go.disabled = false;
  });
  document.getElementById('copy').addEventListener('click', function () { if (navigator.clipboard) navigator.clipboard.writeText(out.textContent).then(function () { status.textContent = 'Copy ho gaya ✓'; }, function () {}); });
})();
