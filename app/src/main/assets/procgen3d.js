/* JARVIS v1.11 3D builders: part-spec (jarvis-spec-2) and vector logos (jarvis-logo-1). Uses the global THREE bundle. */
(function(){
'use strict';
var D2R=Math.PI/180;
function col(c,def){ try{ return new THREE.Color(c||def||'#9aa4ad'); }catch(e){ return new THREE.Color(def||'#9aa4ad'); } }
function makeMat(m){
  m=m||{}; var o={color:col(m.color), roughness:m.roughness!=null?m.roughness:0.5, metalness:m.metalness!=null?m.metalness:0};
  if(m.opacity!=null&&m.opacity<1){ o.transparent=true; o.opacity=m.opacity; o.depthWrite=m.opacity>0.6; }
  if(m.emissive){ o.emissive=col(m.emissive); o.emissiveIntensity=m.emissiveIntensity!=null?m.emissiveIntensity:1; }
  if(m.clearcoat){ o.clearcoat=m.clearcoat; o.clearcoatRoughness=0.12; }
  return new THREE.MeshPhysicalMaterial(o);
}
var LOD=1;function S(n,lo){return Math.max(lo||3,Math.round(n*LOD));}
function v(a,i,d){ return (a&&a[i]!=null&&isFinite(a[i]))?+a[i]:(d||0); }
function dim(p,k,d){ var x=p.dims&&p.dims[k]; return (x!=null&&isFinite(x))?+x:d; }
function centred(g){ g.computeBoundingBox(); var c=g.boundingBox.getCenter(new THREE.Vector3()); g.translate(-c.x,-c.y,-c.z); return g; }
function geometry(p){
  var s=p.shape||'box', g;
  switch(s){
    case 'rbox': { var w=dim(p,'w',10),h=dim(p,'h',10),d=dim(p,'d',10), r=Math.min(dim(p,'cr',0.5), Math.min(w,h,d)/2*0.98);
      g=THREE.RoundedBoxGeometry? new THREE.RoundedBoxGeometry(w,h,d,S(4,1),Math.max(r,0.0001)) : new THREE.BoxGeometry(w,h,d); break; }
    case 'cylinder': g=new THREE.CylinderGeometry(dim(p,'rt',dim(p,'r',5)),dim(p,'rb',dim(p,'r',5)),dim(p,'h',10),S(48,6)); break;
    case 'cone': g=new THREE.ConeGeometry(dim(p,'r',5),dim(p,'h',10),dim(p,'seg',0)>=3?Math.round(dim(p,'seg',4)):S(48,6)); break;
    case 'sphere': g=new THREE.SphereGeometry(dim(p,'r',5),S(48,8),S(32,6)); g.scale(dim(p,'sx',1),dim(p,'sy',1),dim(p,'sz',1)); break;
    case 'capsule': g=new THREE.CapsuleGeometry(dim(p,'r',2),dim(p,'len',6),S(8,2),S(24,6)); break;
    case 'torus': g=new THREE.TorusGeometry(dim(p,'r',5),dim(p,'t',1),S(24,6),S(72,12),dim(p,'arc',360)*D2R); break;
    case 'lathe': { var pts=(p.points||[]).map(function(q){return new THREE.Vector2(Math.abs(v(q,0)),v(q,1));});
      g=centred(new THREE.LatheGeometry(pts,S(72,8))); break; }
    case 'extrude': { var sh=new THREE.Shape(); (p.points||[]).forEach(function(q,i){ if(i===0) sh.moveTo(v(q,0),v(q,1)); else sh.lineTo(v(q,0),v(q,1)); });
      var b=dim(p,'bevel',0), dd=dim(p,'d',2);
      g=centred(new THREE.ExtrudeGeometry(sh,{depth:Math.max(dd-2*b,0.01),bevelEnabled:b>0,bevelThickness:b,bevelSize:b,bevelSegments:4,curveSegments:24})); break; }
    case 'tube': { var c=(p.points||[]).map(function(q){return new THREE.Vector3(v(q,0),v(q,1),v(q,2));});
      g=centred(new THREE.TubeGeometry(new THREE.CatmullRomCurve3(c),S(64,8),dim(p,'r',0.5),S(16,5),false)); break; }
    default: g=new THREE.BoxGeometry(dim(p,'w',10),dim(p,'h',10),dim(p,'d',10));
  }
  return g;
}
/** Builds a jarvis-spec-2 object into a Group whose direct children are the named parts (cm units). */
function buildSpec(spec){
  if(typeof spec==='string') spec=JSON.parse(spec);
  var root=new THREE.Group(); root.name=spec.name||'model';
  var mats={}; Object.keys(spec.materials||{}).forEach(function(k){ mats[k]=makeMat(spec.materials[k]); });
  var def=makeMat({});
  (spec.parts||[]).forEach(function(p){
    var grp=new THREE.Group(); grp.name=p.name; grp.userData.label=p.label||p.name; if(p.parent) grp.userData.parent=p.parent;
    grp.position.set(v(p.pos,0),v(p.pos,1),v(p.pos,2));
    var geo=geometry(p), m=mats[p.material]||def, rep=p.repeat||[1,1,1], st=p.step||[0,0,0];
    for(var i=0;i<rep[0];i++) for(var j=0;j<(rep[1]||1);j++) for(var k=0;k<(rep[2]||1);k++){
      var mesh=new THREE.Mesh(geo,m); mesh.castShadow=true; mesh.receiveShadow=true;
      mesh.rotation.set(v(p.rot,0)*D2R,v(p.rot,1)*D2R,v(p.rot,2)*D2R,'XYZ');
      mesh.position.set(i*v(st,0),j*v(st,1),k*v(st,2)); grp.add(mesh);
    }
    root.add(grp);
  });
  return root;
}

// ------------------------------------------------------------------ vector logos
function gradientColors(geo,stops,size){
  var pos=geo.attributes.position, cols=new Float32Array(pos.count*3), cs=stops.map(function(s){return col(s);}), tmp=new THREE.Color();
  for(var i=0;i<pos.count;i++){ var t=Math.min(1,Math.max(0,( (pos.getX(i)/size+0.5) + (0.5-pos.getY(i)/size) )/2)); // bottom-left -> top-right
    var f=(1-t)*(cs.length-1), a=Math.floor(f), b=Math.min(cs.length-1,a+1); tmp.copy(cs[a]).lerp(cs[b],f-a); cols[i*3]=tmp.r; cols[i*3+1]=tmp.g; cols[i*3+2]=tmp.b; }
  geo.setAttribute('color',new THREE.BufferAttribute(cols,3));
}
function roundedRect(w,h,r){ var s=new THREE.Shape(), x=-w/2, y=-h/2;
  s.moveTo(x+r,y); s.lineTo(x+w-r,y); s.quadraticCurveTo(x+w,y,x+w,y+r); s.lineTo(x+w,y+h-r); s.quadraticCurveTo(x+w,y+h,x+w-r,y+h);
  s.lineTo(x+r,y+h); s.quadraticCurveTo(x,y+h,x,y+h-r); s.lineTo(x,y+r); s.quadraticCurveTo(x,y,x+r,y); return s; }
/** jarvis-logo-1: {name, tile:{shape:'rounded'|'circle'|'none', color, gradient:[..], depth}, layers:[{svg, color?, depth, raise}]} -> Group, 2 units tall. */
function buildLogo(spec){
  if(typeof spec==='string') spec=JSON.parse(spec);
  if(!THREE.SVGLoader) throw new Error('SVGLoader missing');
  var root=new THREE.Group(); root.name=spec.name||'logo';
  var tile=spec.tile||{shape:'none'}, T=2.0, hasTile=tile.shape&&tile.shape!=='none';
  var glyphSize=hasTile?(tile.glyph||0.66)*T:T, td=(tile.depth||0.16)*T;
  // collect every layer's shapes in SVG units first, so all layers share one transform
  var loader=new THREE.SVGLoader(), layers=[], bb=new THREE.Box2();
  (spec.layers||[]).forEach(function(L,li){
    var data=loader.parse(L.svg), items=[];
    data.paths.forEach(function(path){
      var st=path.userData&&path.userData.style||{}; var fill=L.color||st.fill;
      if(!fill||fill==='none'||fill==='transparent') { if(!L.color) return; }
      var shapes=THREE.SVGLoader.createShapes(path); if(!shapes.length) return;
      shapes.forEach(function(s){ s.getPoints(12).forEach(function(p){ bb.expandByPoint(p); }); });
      items.push({shapes:shapes,color:fill||'#ffffff',name:(path.userData&&path.userData.node&&path.userData.node.id)||''});
    });
    layers.push({L:L,items:items,li:li});
  });
  if(bb.isEmpty()) throw new Error('logo has no fillable shapes');
  var bs=bb.getSize(new THREE.Vector2()), bc=bb.getCenter(new THREE.Vector2()), k=glyphSize/Math.max(bs.x,bs.y);
  if(hasTile){
    var tg, tm;
    if(tile.shape==='circle'){ tg=new THREE.CylinderGeometry(T/2,T/2,td,96); tg.rotateX(Math.PI/2); }
    else { tg=new THREE.ExtrudeGeometry(roundedRect(T,T,T*(tile.radius||0.225)),{depth:td-0.04*T,bevelEnabled:true,bevelThickness:0.02*T,bevelSize:0.02*T,bevelSegments:4,curveSegments:24}); centred(tg); }
    if(tile.gradient&&tile.gradient.length>1){ gradientColors(tg,tile.gradient,T); tm=new THREE.MeshPhysicalMaterial({vertexColors:true,roughness:0.42,clearcoat:0.3,envMapIntensity:0.55}); }
    else tm=new THREE.MeshPhysicalMaterial({color:col(tile.color,'#ffffff'),roughness:0.42,clearcoat:0.3,envMapIntensity:0.55});
    var tmesh=new THREE.Mesh(tg,tm); tmesh.castShadow=tmesh.receiveShadow=true;
    var tgp=new THREE.Group(); tgp.name='tile'; tgp.userData.label=tile.label||'Base tile'; tgp.add(tmesh); root.add(tgp);
  }
  var base=hasTile?td/2:0;
  layers.forEach(function(ly){
    var L=ly.L, depth=(L.depth!=null?L.depth:0.08)*T, z0=base+(L.z||0)*T;
    var grp=new THREE.Group(); grp.name=L.name||('layer_'+(ly.li+1)); grp.userData.label=L.label||grp.name;
    ly.items.forEach(function(it,ii){
      // extrude in SVG units (depth / k), so after scaling by k the thickness is exactly [depth]
      var g=new THREE.ExtrudeGeometry(it.shapes,{depth:depth/k,bevelEnabled:true,bevelThickness:Math.min(depth*0.25,0.012*T)/k,bevelSize:Math.min(0.006*T,depth*0.3)/k,bevelSegments:3,curveSegments:24});
      // SVG y points down: mirror y and z together (keeps the winding), then fit into the logo frame
      g.translate(-bc.x,-bc.y,0); g.scale(k,-k,-k);
      g.translate(0,0,z0+depth+ii*(L.stack||0)*T);
      var m=new THREE.MeshPhysicalMaterial({color:col(it.color),roughness:L.roughness!=null?L.roughness:0.42,metalness:L.metalness||0,clearcoat:0.25,envMapIntensity:0.55});
      var mesh=new THREE.Mesh(g,m); mesh.castShadow=mesh.receiveShadow=true; grp.add(mesh);
    });
    root.add(grp);
  });
  return root;
}

// ------------------------------------------------------------------ photo/logo image -> traced SVG layers
/** Traces a logo image (canvas-readable) into jarvis-logo-1 layers: colour-quantise, then trace each colour's outline. */
function traceImage(img,maxColors){
  var N=160, cv=document.createElement('canvas'), w=img.width, h=img.height, s=N/Math.max(w,h);
  cv.width=Math.max(8,Math.round(w*s)); cv.height=Math.max(8,Math.round(h*s));
  var cx=cv.getContext('2d'); cx.drawImage(img,0,0,cv.width,cv.height);
  var W=cv.width,H=cv.height,px=cx.getImageData(0,0,W,H).data;
  function at(x,y){ var i=(y*W+x)*4; return [px[i],px[i+1],px[i+2],px[i+3]]; }
  function d2(a,b){ return (a[0]-b[0])*(a[0]-b[0])+(a[1]-b[1])*(a[1]-b[1])+(a[2]-b[2])*(a[2]-b[2]); }
  // background = most common border colour
  var border={}, bk=null, bn=0;
  for(var x=0;x<W;x++) for(var y=0;y<H;y+=(x===0||x===W-1)?1:H-1){ var c=at(x,y); var key=(c[3]<40)?'t':(c[0]>>4)+','+(c[1]>>4)+','+(c[2]>>4); border[key]=(border[key]||0)+1; if(border[key]>bn){bn=border[key];bk=key;} }
  var bg=bk==='t'?null:bk.split(',').map(function(q){return (+q)*16+8;});
  function isBg(c){ return c[3]<40 || (bg && d2(c,bg)<55*55); }
  // k-means on foreground pixels
  var fg=[]; for(var y2=0;y2<H;y2++) for(var x2=0;x2<W;x2++){ var c2=at(x2,y2); if(!isBg(c2)) fg.push(c2); }
  if(fg.length<20) throw new Error('no logo shape found in the picture');
  var K=Math.min(maxColors||4,fg.length), cent=[]; for(var i=0;i<K;i++) cent.push(fg[Math.floor((i+0.5)*fg.length/K)].slice(0,3));
  for(var it=0;it<8;it++){ var sum=cent.map(function(){return [0,0,0,0];});
    fg.forEach(function(c){ var bi=0,bd=1e18; cent.forEach(function(q,qi){ var dd=d2(c,q); if(dd<bd){bd=dd;bi=qi;} }); var S=sum[bi]; S[0]+=c[0];S[1]+=c[1];S[2]+=c[2];S[3]++; });
    cent=cent.map(function(q,qi){ var S=sum[qi]; return S[3]?[S[0]/S[3],S[1]/S[3],S[2]/S[3]]:q; }); }
  // merge near-identical centres
  var merged=[]; cent.forEach(function(q){ if(!merged.some(function(m){return d2(m,q)<40*40;})) merged.push(q); }); cent=merged;
  var label=new Int16Array(W*H).fill(-1);
  for(var y3=0;y3<H;y3++) for(var x3=0;x3<W;x3++){ var c3=at(x3,y3); if(isBg(c3)) continue; var bi=0,bd=1e18; cent.forEach(function(q,qi){ var dd=d2(c3,q); if(dd<bd){bd=dd;bi=qi;} }); label[y3*W+x3]=bi; }
  // background-coloured areas NOT connected to the border (e.g. a white phone glyph inside a green bubble) are part of the logo
  if(bg){ var seen=new Uint8Array(W*H), st=[]; for(var bx=0;bx<W;bx++){ st.push(bx); st.push((H-1)*W+bx); } for(var by=0;by<H;by++){ st.push(by*W); st.push(by*W+W-1); }
    while(st.length){ var pi=st.pop(); if(seen[pi]||label[pi]>=0) continue; seen[pi]=1; var px0=pi%W, py0=(pi/W)|0;
      if(px0>0) st.push(pi-1); if(px0<W-1) st.push(pi+1); if(py0>0) st.push(pi-W); if(py0<H-1) st.push(pi+W); }
    var inner=-1; for(var q=0;q<W*H;q++){ if(label[q]<0&&!seen[q]){ if(inner<0){ inner=cent.length; cent.push(bg.slice()); } label[q]=inner; } } }
  // 2 passes of a 3x3 majority filter, then fold tiny specks (anti-aliased edges) into their neighbours
  for(var pass=0;pass<2;pass++){ var nl=new Int16Array(label);
    for(var yy=1;yy<H-1;yy++) for(var xx=1;xx<W-1;xx++){ var cnt={},best=label[yy*W+xx],bn2=0;
      for(var dy=-1;dy<=1;dy++) for(var dx=-1;dx<=1;dx++){ var lv=label[(yy+dy)*W+xx+dx]; cnt[lv]=(cnt[lv]||0)+1; if(cnt[lv]>bn2){bn2=cnt[lv];best=lv;} }
      if(bn2>=5) nl[yy*W+xx]=best; }
    label=nl; }
  var comp=new Int32Array(W*H).fill(-1), minSize=Math.max(12,Math.round(W*H*0.0015));
  for(var s0=0;s0<W*H;s0++){ if(comp[s0]>=0||label[s0]<0) continue; var lab=label[s0], stack=[s0], mem=[], nb={}; comp[s0]=s0;
    while(stack.length){ var p=stack.pop(); mem.push(p); var px1=p%W, py1=(p/W)|0; [[px1-1,py1],[px1+1,py1],[px1,py1-1],[px1,py1+1]].forEach(function(n){ if(n[0]<0||n[1]<0||n[0]>=W||n[1]>=H) return; var ni=n[1]*W+n[0];
      if(label[ni]===lab){ if(comp[ni]<0){ comp[ni]=s0; stack.push(ni); } } else nb[label[ni]]=(nb[label[ni]]||0)+1; }); }
    if(mem.length<minSize){ var to=-1,tn=0; Object.keys(nb).forEach(function(k){ if(nb[k]>tn){tn=nb[k];to=+k;} }); mem.forEach(function(p){ label[p]=to; }); } }
  var counts=cent.map(function(){return 0;}); for(var q2=0;q2<W*H;q2++) if(label[q2]>=0) counts[label[q2]]++;
  function pathFor(test){
    // directed boundary edges around "in" pixels, chained into loops (even-odd fill makes holes work)
    var edges=new Map(); function add(ax,ay,bx,by){ var k=ax+','+ay; var l=edges.get(k); if(!l){l=[];edges.set(k,l);} l.push([bx,by]); }
    for(var y=0;y<H;y++) for(var x=0;x<W;x++){ if(!test(x,y)) continue;
      if(y===0||!test(x,y-1)) add(x,y,x+1,y); if(x===W-1||!test(x+1,y)) add(x+1,y,x+1,y+1);
      if(y===H-1||!test(x,y+1)) add(x+1,y+1,x,y+1); if(x===0||!test(x-1,y)) add(x,y+1,x,y); }
    var d='';
    edges.forEach(function(list,key){ while(list.length){ var st=key.split(',').map(Number), pts=[st], cur=list.pop(), guard=0;
        while(guard++<100000){ pts.push(cur); var k2=cur[0]+','+cur[1]; if(cur[0]===st[0]&&cur[1]===st[1]) break; var nl=edges.get(k2); if(!nl||!nl.length) break; cur=nl.pop(); }
        if(pts.length<4) continue;
        // drop collinear points, then one Chaikin pass to soften the pixel stairs
        var q=[]; for(var i=0;i<pts.length-1;i++){ var a=pts[(i-1+pts.length-1)%(pts.length-1)], b=pts[i], c=pts[i+1]; if((b[0]-a[0])*(c[1]-b[1])!==(b[1]-a[1])*(c[0]-b[0])) q.push(b); }
        if(q.length<3) continue;
        var sm=[]; for(var j=0;j<q.length;j++){ var p0=q[j], p1=q[(j+1)%q.length]; sm.push([0.75*p0[0]+0.25*p1[0],0.75*p0[1]+0.25*p1[1]],[0.25*p0[0]+0.75*p1[0],0.25*p0[1]+0.75*p1[1]]); }
        d+='M'+sm.map(function(p){return p[0].toFixed(2)+' '+p[1].toFixed(2);}).join('L')+'Z'; } });
    return d;
  }
  function hex(c){ return '#'+c.map(function(v){ return ('0'+Math.round(Math.max(0,Math.min(255,v))).toString(16)).slice(-2); }).join(''); }
  var order=cent.map(function(c,i){return i;}).sort(function(a,b){return counts[b]-counts[a];});
  var vb='viewBox="0 0 '+W+' '+H+'"', layers=[];
  // base layer: every foreground pixel, in the most common colour; then the other colours raised on top
  layers.push({name:'base',label:'Logo base',color:hex(cent[order[0]]),depth:0.09,z:0,
    svg:'<svg xmlns="http://www.w3.org/2000/svg" '+vb+'><path fill-rule="evenodd" fill="'+hex(cent[order[0]])+'" d="'+pathFor(function(x,y){return label[y*W+x]>=0;})+'"/></svg>'});
  order.slice(1).forEach(function(ci,n){ if(counts[ci]<W*H*0.002) return;
    layers.push({name:'color_'+(n+1),label:'Colour '+(n+1),color:hex(cent[ci]),depth:0.03,z:0.09,
      svg:'<svg xmlns="http://www.w3.org/2000/svg" '+vb+'><path fill-rule="evenodd" fill="'+hex(cent[ci])+'" d="'+pathFor(function(x,y){return label[y*W+x]===ci;})+'"/></svg>'}); });
  return {format:'jarvis-logo-1',name:'logo',tile:(bg&&d2(bg,[255,255,255])>60*60)?{shape:'rounded',color:hex(bg),glyph:0.8}:{shape:'none'},layers:layers,traced:true};
}

window.JARVIS_PROC={ setLod:function(f){ LOD=(f>0&&f<=1)?f:1; }, buildSpec:buildSpec, buildLogo:buildLogo, traceImage:traceImage, makeMat:makeMat };
})();
