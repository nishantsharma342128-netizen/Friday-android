(function () {
  'use strict';
  var $ = function (id) { return document.getElementById(id); };
  var qs = [], i = 0, score = 0, answered = false;
  function show(id, on) { $(id).hidden = !on; }
  function valid(q) { return q && typeof q.question === 'string' && Array.isArray(q.options) && q.options.length >= 2 && typeof q.answer === 'number' && q.answer >= 0 && q.answer < q.options.length; }
  $('make').addEventListener('click', async function () {
    var topic = $('topic').value.trim() || 'General knowledge', n = parseInt($('count').value, 10) || 8, level = $('level').value;
    $('make').disabled = true; $('status').innerHTML = '<span class="spinner"></span> Quiz ban raha hai…';
    try {
      var data = await AI.askJson('Create a ' + level + ' multiple-choice quiz with ' + n + ' questions about "' + topic + '". Return ONLY JSON: {"questions":[{"question":"...","options":["a","b","c","d"],"answer":0,"explain":"one short line"}]}. answer = index of the correct option.');
      qs = (data.questions || data || []).filter(valid).slice(0, n);
      if (!qs.length) throw new Error('Quiz samajh nahi aaya, dobara try karo.');
      i = 0; score = 0; $('status').textContent = ''; show('setup', false); show('done', false); show('quiz', true); ask();
    } catch (e) { $('status').textContent = e.message; }
    $('make').disabled = false;
  });
  function ask() {
    var q = qs[i]; answered = false;
    $('qnum').textContent = 'Q' + (i + 1) + ' / ' + qs.length; $('score').textContent = 'Score ' + score;
    $('question').textContent = q.question; $('explain').textContent = ''; show('next', false);
    var box = $('options'); box.innerHTML = '';
    q.options.forEach(function (o, k) {
      var b = document.createElement('button'); b.type = 'button'; b.className = 'opt'; b.textContent = o;
      b.addEventListener('click', function () { pick(k, b); }); box.appendChild(b);
    });
  }
  function pick(k, b) {
    if (answered) return; answered = true; var q = qs[i];
    var all = $('options').children;
    for (var j = 0; j < all.length; j++) { all[j].disabled = true; if (j === q.answer) all[j].classList.add('right'); }
    if (k === q.answer) score++; else b.classList.add('wrong');
    $('explain').textContent = q.explain || ''; $('score').textContent = 'Score ' + score; show('next', true);
  }
  $('next').addEventListener('click', function () { i++; if (i < qs.length) ask(); else { show('quiz', false); show('done', true); $('final').textContent = '🎉 Score: ' + score + ' / ' + qs.length; try { localStorage.setItem('quiz_best', String(Math.max(score, parseInt(localStorage.getItem('quiz_best') || '0', 10)))); } catch (e) {} } });
  $('again').addEventListener('click', function () { show('done', false); show('setup', true); });
})();
