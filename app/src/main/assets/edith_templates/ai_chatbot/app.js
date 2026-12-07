(function () {
  'use strict';
  var chat = document.getElementById('chat'), form = document.getElementById('chatForm'), msg = document.getElementById('msg'), status = document.getElementById('status');
  var nameEl = document.getElementById('botName'), roleEl = document.getElementById('botRole'), sendBtn = document.getElementById('send');
  var history = [];
  try { history = JSON.parse(localStorage.getItem('bot_history') || '[]'); } catch (e) { history = []; }
  try { var cfg = JSON.parse(localStorage.getItem('bot_cfg') || 'null'); if (cfg) { nameEl.value = cfg.name || nameEl.value; roleEl.value = cfg.role || roleEl.value; } } catch (e) {}
  function saveCfg() { try { localStorage.setItem('bot_cfg', JSON.stringify({ name: nameEl.value, role: roleEl.value })); } catch (e) {} }
  nameEl.addEventListener('change', saveCfg); roleEl.addEventListener('change', saveCfg);
  function bubble(who, text) {
    var d = document.createElement('div'); d.className = 'msg ' + who; d.textContent = text; chat.appendChild(d); chat.scrollTop = chat.scrollHeight; return d;
  }
  function render() { chat.innerHTML = ''; bubble('bot', 'Hi! Main ' + (nameEl.value || 'Bot') + ' hoon. Bolo kya poochna hai?'); history.forEach(function (h) { bubble(h.role === 'user' ? 'you' : 'bot', h.parts[0].text); }); }
  render();
  form.addEventListener('submit', async function (ev) {
    ev.preventDefault();
    var t = msg.value.trim(); if (!t) return;
    msg.value = ''; bubble('you', t); var wait = bubble('bot', '…'); sendBtn.disabled = true; status.textContent = '';
    try {
      var sys = 'You are ' + (nameEl.value || 'Bot') + ', ' + (roleEl.value || 'a helpful assistant') + '. Keep answers short (2-5 lines). You are an AI, not a human, never claim to be alive.';
      var ans = await AI.ask(t, { system: sys, history: history.slice(-12) });
      wait.textContent = ans;
      history.push({ role: 'user', parts: [{ text: t }] }, { role: 'model', parts: [{ text: ans }] });
      history = history.slice(-24);
      try { localStorage.setItem('bot_history', JSON.stringify(history)); } catch (e) {}
    } catch (e) { wait.remove(); status.textContent = e.message; status.className = 'err'; }
    sendBtn.disabled = false;
  });
  document.getElementById('clear').addEventListener('click', function () { history = []; try { localStorage.removeItem('bot_history'); } catch (e) {} render(); });
})();
