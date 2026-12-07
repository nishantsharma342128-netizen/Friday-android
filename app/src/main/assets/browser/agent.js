/* v1.30 JARVIS Browser agent: reads the page (DOM), finds products/prices, highlights, clicks, types. Injected by BrowserActivity.
   Every function returns JSON text. Never reads or fills password fields. */
(function(){
if (window.JA && window.JA.v === 3) return;
var RISKY = /\b(buy now|buy|place order|order now|checkout|check out|proceed to pay|pay now|pay|payment|make payment|confirm order|send|submit|post|publish|delete|remove account|transfer|book now|subscribe|donate|kharid|bhejo|bhej do)\b|खरीद|भुगतान|भेज/i;
function vis(e){ if(!e||!e.getBoundingClientRect) return false; var r=e.getBoundingClientRect(); if(r.width<2||r.height<2) return false; var s=getComputedStyle(e); return s.visibility!=='hidden'&&s.display!=='none'&&s.opacity!=='0'; }
function txt(e){ return ((e.innerText||e.value||e.getAttribute('aria-label')||e.getAttribute('title')||e.getAttribute('alt')||e.getAttribute('placeholder')||'')+'').replace(/\s+/g,' ').trim().slice(0,90); }
function price(s){ var m=(s||'').replace(/\u00a0/g,' ').match(/(?:₹|Rs\.?|INR)\s?([\d,]+(?:\.\d+)?)/i); return m?parseFloat(m[1].replace(/,/g,'')):null; }
function captcha(){
  if (document.querySelector('iframe[src*="recaptcha"],iframe[src*="hcaptcha"],iframe[src*="turnstile"],iframe[title*="challenge" i],.g-recaptcha,.h-captcha,#captcha,[name="captcha"],input[name*="captcha" i],.cf-turnstile')) return true;
  var b=(document.body&&document.body.innerText||'').slice(0,3000);
  return /i'?m not a robot|verify you are human|are you a robot|enter the characters you see|captcha|unusual traffic/i.test(b);
}
function elements(){
  var sel='a[href],button,input:not([type=hidden]),select,textarea,[role=button],[role=link],[onclick],[contenteditable=true],summary,label[for]';
  var out=[], n=0, all=document.querySelectorAll(sel);
  for (var k=0;k<all.length && out.length<160;k++){
    var e=all[k]; if(!vis(e)) continue;
    var r=e.getBoundingClientRect();
    var tag=e.tagName.toLowerCase(), type=(e.getAttribute('type')||'').toLowerCase();
    var t=txt(e); if(!t && tag==='a' && !e.querySelector('img')) continue;
    var id=n++; e.setAttribute('data-ja', id);
    var o={i:id, tag:tag, text:t};
    if(type) o.type=type;
    if(e.name) o.name=(e.name+'').slice(0,40);
    if(tag==='a') o.href=(e.href||'').slice(0,160);
    if(e.placeholder) o.ph=e.placeholder.slice(0,50);
    if(type==='password' || /password|passcode|otp|cvv|pin/i.test((e.name||'')+' '+(e.id||'')+' '+(e.autocomplete||''))) o.secret=true;
    if(RISKY.test(t) || type==='submit') o.risky=true;
    if(r.top>innerHeight || r.bottom<0) o.off=true;
    out.push(o);
  }
  return out;
}
function cardOut(out,seen,title,prices,rating,link){
  var href=link&&link.href||''; if(!href||seen.has(href)||!title) return;
  title=title.replace(/\s+/g,' ').trim(); if(title.length<8||/out of 5 stars|^\d+(\.\d)?\s|^(sponsored|most purchased|with microphone)$/i.test(title)) return;
  if(/\/s\?k=|\/search\?|[?&]rh=|sponsored-ads/i.test(href)) return;
  seen.add(href); if(link.getAttribute('data-ja')==null) link.setAttribute('data-ja','p'+out.length);
  var ps=prices.filter(function(v){return v}); out.push({title:title.slice(0,140),price:ps.length?Math.min.apply(null,ps.slice(0,2)):null,rating:rating||null,link:href.slice(0,300),i:link.getAttribute('data-ja')});
}
function products(){
  var seen=new Set(), out=[];
  // Amazon: real result cards
  var az=document.querySelectorAll('[data-component-type="s-search-result"],div[data-asin]:not([data-asin=""]).s-result-item');
  for (var a=0;a<az.length && out.length<40;a++){
    var c=az[a], h=c.querySelector('h2'), link=c.querySelector('h2 a,a.a-link-normal[href*="/dp/"],a[href*="/dp/"]');
    var pr=Array.prototype.map.call(c.querySelectorAll('.a-price .a-offscreen,.a-price-whole'),function(x){return price('₹'+x.textContent.replace(/[^\d.,]/g,''))});
    var rt=(c.querySelector('.a-icon-alt')||{}).textContent||''; var r=parseFloat((rt.match(/([1-5](?:\.\d)?) out of 5/)||[])[1]);
    cardOut(out,seen,(h&&h.innerText)||(link&&link.getAttribute('aria-label'))||'',pr,isNaN(r)?null:r,link);
  }
  if(out.length>=3) return out;
  var nodes=document.querySelectorAll('div,span,p,a');
  for (var k=0;k<nodes.length && out.length<40;k++){
    var e=nodes[k]; if(e.children.length>2) continue;
    var t=(e.innerText||'').trim(); if(t.length>40 || !/(₹|Rs\.?)\s?[\d,]{2,}/.test(t)) continue;
    var p=price(t); if(!p) continue;
    var c=e, link=null;
    for (var d=0; d<8 && c && c!==document.body; d++){ c=c.parentElement; if(!c) break; link=c.querySelector('a[href]') || (c.tagName==='A'?c:null); if(link && (c.innerText||'').length>40) break; }
    if(!c||!link) continue;
    var title='';
    var cand=c.querySelectorAll('a[title],img[alt],h2,h3,h4,[class*="title" i],[class*="name" i],a');
    for (var j=0;j<cand.length;j++){ var x=(cand[j].getAttribute('title')||cand[j].getAttribute('alt')||cand[j].innerText||'').replace(/\s+/g,' ').trim(); if(x.length>=12 && !/(₹|Rs\.)/.test(x) && !/out of 5|^\d/.test(x) && x.length<=180){ title=x; break; } }
    var ct=(c.innerText||'').replace(/\s+/g,' ');
    var rating=parseFloat((ct.match(/\b([1-5](?:\.\d)?)\s?(?:★|out of 5|stars?)/i)||[])[1]);
    var prices=(ct.match(/(?:₹|Rs\.?)\s?[\d,]+/g)||[]).map(price);
    cardOut(out,seen,title,prices.length?prices:[p],isNaN(rating)?null:rating,link);
  }
  return out;
}
function mainText(){
  var root=document.querySelector('article,main,[role=main]')||document.body; if(!root) return '';
  var c=root.cloneNode(true); c.querySelectorAll('script,style,noscript,nav,footer,header,svg,form').forEach(function(x){x.remove()});
  return (c.innerText||'').replace(/[ \t\u00a0]+/g,' ').replace(/ *\n */g,'\n').replace(/\n{3,}/g,'\n\n').trim().slice(0,12000);
}
function el(i){ return document.querySelector('[data-ja="'+i+'"]'); }
function mark(e,label){
  var old=document.getElementById('__ja_hl'); if(old) old.remove();
  if(!e) return;
  e.scrollIntoView({block:'center',behavior:'instant'});
  var r=e.getBoundingClientRect(), d=document.createElement('div'); d.id='__ja_hl';
  d.style.cssText='position:fixed;z-index:2147483647;pointer-events:none;border:3px solid #FA963D;border-radius:8px;box-shadow:0 0 0 4000px rgba(0,0,0,.18);left:'+(r.left-4)+'px;top:'+(r.top-4)+'px;width:'+(r.width+8)+'px;height:'+(r.height+8)+'px';
  if(label){ var b=document.createElement('div'); b.textContent=label; b.style.cssText='position:absolute;left:0;top:-26px;background:#FA963D;color:#231200;font:bold 13px sans-serif;padding:3px 8px;border-radius:6px;white-space:nowrap'; d.appendChild(b); }
  document.documentElement.appendChild(d); setTimeout(function(){ if(d.parentNode) d.remove(); }, 2600);
}
window.JA={ v:3,
  snapshot:function(withText){ return JSON.stringify({url:location.href,title:document.title,captcha:captcha(),
     login:!!document.querySelector('input[type=password]'), elements:elements(), products:products(), text:withText?mainText():'', scrollY:scrollY, height:document.documentElement.scrollHeight}); },
  text:function(){ return JSON.stringify({url:location.href,title:document.title,text:mainText(),html:document.documentElement.outerHTML.length}); },
  highlight:function(i,label){ mark(el(i),label); return JSON.stringify({ok:!!el(i)}); },
  click:function(i,allowRisky){ var e=el(i); if(!e) return JSON.stringify({ok:false,why:'element nahi mila'});
     var t=txt(e); if(!allowRisky && (RISKY.test(t)||(e.getAttribute('type')||'').toLowerCase()==='submit')) return JSON.stringify({ok:false,needConfirm:true,text:t});
     mark(e,'👆 '+t.slice(0,30)); if(e.tagName==='A' && e.target==='_blank') e.removeAttribute('target'); e.click(); return JSON.stringify({ok:true,text:t}); },
  type:function(i,value,submit){ var e=el(i); if(!e) return JSON.stringify({ok:false,why:'field nahi mila'});
     var meta=((e.name||'')+' '+(e.id||'')+' '+(e.autocomplete||'')+' '+(e.getAttribute('type')||'')).toLowerCase();
     if(/password|passcode|otp|cvv|pin|card/.test(meta)) return JSON.stringify({ok:false,secret:true,why:'password/OTP/card JARVIS nahi bharta — tum khud bharo'});
     mark(e,'⌨️ '+value.slice(0,24)); e.focus();
     var proto=e.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype; var setter=Object.getOwnPropertyDescriptor(proto,'value');
     if(e.isContentEditable){ e.textContent=value; } else if(setter&&setter.set){ setter.set.call(e,value); } else { e.value=value; }
     e.dispatchEvent(new Event('input',{bubbles:true})); e.dispatchEvent(new Event('change',{bubbles:true}));
     if(submit){ var f=e.form; e.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,bubbles:true}));
       if(f){ if(f.requestSubmit) f.requestSubmit(); else f.submit(); } }
     return JSON.stringify({ok:true}); },
  scroll:function(dir){ window.scrollBy(0,(dir==='up'?-1:1)*innerHeight*0.85); return JSON.stringify({ok:true,y:scrollY,h:document.documentElement.scrollHeight}); },
  publish:function(){ /* Netlify Drop: put the site ZIP from the app into the drop input */
     var inp=document.querySelector('#drop-hero-file')||document.querySelector('input[type=file][accept*=zip]')||Array.prototype.find.call(document.querySelectorAll('input[type=file]'),function(x){return !x.hasAttribute('webkitdirectory')});
     if(!inp) return JSON.stringify({ok:false,why:'drop box nahi mila'});
     var b64=JBrowser.zipB64(); if(!b64) return JSON.stringify({ok:false,why:'zip nahi mila'});
     var bin=atob(b64), u=new Uint8Array(bin.length); for(var k=0;k<bin.length;k++) u[k]=bin.charCodeAt(k);
     var f=new File([u],JBrowser.zipName(),{type:'application/zip'}); var dt=new DataTransfer(); dt.items.add(f);
     inp.files=dt.files; inp.dispatchEvent(new Event('change',{bubbles:true})); return JSON.stringify({ok:true}); },
  published:function(){ var links=Array.prototype.map.call(document.querySelectorAll('a[href]'),function(a){return a.href}).filter(function(h){return /^https:\/\/[a-z0-9-]+\.netlify\.app\/?$/i.test(h)});
     var body=(document.body&&document.body.innerText)||''; var pw=(body.match(/protected with this password[^:]*:\s*([^\s]+)/i)||[])[1]||'';
     return JSON.stringify({url:links[0]||'', anon:/expires|stays live for an hour|claim/i.test(body), password:pw, loggedOut:/log in|sign up/i.test(body.slice(0,400))}); }
};
})();
