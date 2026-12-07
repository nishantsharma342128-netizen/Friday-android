/* JARVIS Earth v1.47 — MapLibre GL JS (BSD-3) globe → street map. Keyless sources only.
 * Android (EarthActivity) drives it through window.E.*; it calls back through window.JEarth (if present).
 * Without the Android bridge (box tests / browser) it fetches search + routes itself. */
(function () {
  'use strict';
  var A = window.JEarth || null;                       // Android bridge
  var SRC = {
    sat: 'https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2024_3857/default/g/{z}/{y}/{x}.jpg',
    dem: 'https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png',
    lights: 'https://gibs.earthdata.nasa.gov/wmts/epsg3857/best/VIIRS_Black_Marble/default/2016-01-01/GoogleMapsCompatible_Level8/{z}/{y}/{x}.png'
  };
  var ATTR = {
    sat: '<a href="https://s2maps.eu">Sentinel-2 cloudless by EOX</a> (CC BY-NC-SA 4.0, contains Copernicus Sentinel data)',
    dem: 'Terrain: <a href="https://registry.opendata.aws/terrain-tiles/">AWS Terrain Tiles</a>',
    lights: 'NASA GIBS Black Marble',
    rain: 'Weather data by <a href="https://www.rainviewer.com/">RainViewer</a>',
    route: 'Routes: OSRM / <a href="https://routing.openstreetmap.de">FOSSGIS</a>'
  };
  var S = { style: 'map', layers: { buildings: true, terrain: false, daynight: true, nightlights: false, rain: false, iss: true, quakes: true, flights: false, weather: false, lite: false },
            mode: 'car', me: null, place: null, route: null, ready: false, rainPath: null, reqs: {}, rid: 0 };
  var map, orig = {}, baseIds = [], markers = { place: null, me: null };
  var EMPTY = { type: 'FeatureCollection', features: [] };

  function $(id) { return document.getElementById(id); }
  function toast(t, ms) { var e = $('toast'); e.textContent = t; var cd = $('card'); e.style.bottom = (cd && !cd.classList.contains('hidden') ? cd.offsetHeight + 36 : 96) + 'px'; e.classList.remove('hidden'); clearTimeout(toast.t); toast.t = setTimeout(function () { e.classList.add('hidden'); }, ms || 3500); }
  function call(name) { try { if (A && A[name]) return A[name].apply(A, [].slice.call(arguments, 1)); } catch (e) { } return null; }
  function status(t) { call('onStatus', t); }

  // ------------------------------------------------------------------ sun / terminator (same maths as EarthSun.kt)
  function sun(ms) {
    var d = ms / 86400000 + 2440587.5 - 2451545.0, rad = Math.PI / 180;
    var g = (357.529 + 0.98560028 * d) * rad, q = 280.459 + 0.98564736 * d;
    var L = (q + 1.915 * Math.sin(g) + 0.020 * Math.sin(2 * g)) * rad, e = (23.439 - 0.00000036 * d) * rad;
    var ra = Math.atan2(Math.cos(e) * Math.sin(L), Math.cos(L)) / rad, dec = Math.asin(Math.sin(e) * Math.sin(L)) / rad;
    var gmst = (18.697374558 + 24.06570982441908 * d) % 24;
    var lon = ((ra - gmst * 15) % 360 + 540) % 360 - 180;
    return { lat: dec, lon: lon };
  }
  function nightPolygon(ms) {
    var s = sun(ms), rad = Math.PI / 180, pts = [], dec = Math.abs(s.lat) < 0.01 ? 0.01 : s.lat;
    for (var lon = -180; lon <= 180; lon += 2) {
      var lat = Math.atan(-Math.cos((lon - s.lon) * rad) / Math.tan(dec * rad)) / rad;
      pts.push([lon, Math.max(-85, Math.min(85, lat))]);
    }
    var pole = dec > 0 ? -85 : 85;
    pts.push([180, pole]); pts.push([-180, pole]); pts.push(pts[0]);
    return { type: 'FeatureCollection', features: [{ type: 'Feature', properties: { sunLat: s.lat, sunLon: s.lon }, geometry: { type: 'Polygon', coordinates: [pts] } }] };
  }

  // ------------------------------------------------------------------ style
  function buildStyle(base) {
    var st = JSON.parse(JSON.stringify(base));
    st.projection = { type: 'globe' };
    st.sky = { 'sky-color': '#05121c', 'horizon-color': '#1b5c74', 'fog-color': '#0b2a38', 'sky-horizon-blend': 0.6, 'horizon-fog-blend': 0.5, 'fog-ground-blend': 0.6,
               'atmosphere-blend': ['interpolate', ['linear'], ['zoom'], 0, 1, 6, 0.7, 10, 0] };
    st.sources.satellite = { type: 'raster', tiles: [SRC.sat], tileSize: 256, maxzoom: 15, attribution: ATTR.sat };
    st.sources.dem = { type: 'raster-dem', tiles: [SRC.dem], encoding: 'terrarium', tileSize: 256, maxzoom: 14, attribution: ATTR.dem };
    st.sources.demshade = { type: 'raster-dem', tiles: [SRC.dem], encoding: 'terrarium', tileSize: 256, maxzoom: 14 };
    st.sources.lights = { type: 'raster', tiles: [SRC.lights], tileSize: 256, maxzoom: 8, attribution: ATTR.lights };
    ['daynight', 'route', 'iss', 'isstrack', 'quakes', 'flights', 'weather', 'places'].forEach(function (k) { st.sources[k] = { type: 'geojson', data: EMPTY }; });
    var L = st.layers, firstLabel = 0;
    for (var i = 0; i < L.length; i++) { if (L[i].type === 'symbol') { firstLabel = i; break; } }
    var lower = [
      { id: 'sat', type: 'raster', source: 'satellite', layout: { visibility: 'none' }, paint: { 'raster-fade-duration': 150 } },
      { id: 'lights', type: 'raster', source: 'lights', layout: { visibility: 'none' }, paint: { 'raster-opacity': ['interpolate', ['linear'], ['zoom'], 0, 0.95, 7, 0.8, 9, 0] } }
    ];
    var mid = [
      { id: 'hillshade', type: 'hillshade', source: 'demshade', layout: { visibility: 'none' }, paint: { 'hillshade-shadow-color': '#0b2530', 'hillshade-exaggeration': 0.45 } },
      { id: 'daynight', type: 'fill', source: 'daynight', paint: { 'fill-color': '#000814', 'fill-opacity': ['interpolate', ['linear'], ['zoom'], 0, 0.42, 8, 0.25, 12, 0] } },
      { id: 'route-case', type: 'line', source: 'route', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': '#04121A', 'line-width': ['interpolate', ['linear'], ['zoom'], 5, 5, 16, 14] } },
      { id: 'route-line', type: 'line', source: 'route', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': '#40E6FF', 'line-width': ['interpolate', ['linear'], ['zoom'], 5, 3, 16, 9] } }
    ];
    var top = [
      { id: 'isstrack', type: 'line', source: 'isstrack', paint: { 'line-color': '#40E6FF', 'line-width': 2, 'line-dasharray': [2, 2], 'line-opacity': 0.85 } },
      { id: 'quakes', type: 'circle', source: 'quakes', paint: { 'circle-color': '#FF3B3B', 'circle-opacity': 0.75, 'circle-stroke-color': '#FFD0D0', 'circle-stroke-width': 1,
          'circle-radius': ['interpolate', ['linear'], ['get', 'mag'], 4.5, 4, 6, 9, 8, 18] } },
      { id: 'weather', type: 'symbol', source: 'weather', layout: { 'text-field': ['concat', ['get', 'e'], ' ', ['to-string', ['get', 't']], '°'], 'text-font': ['Noto Sans Bold'], 'text-size': 14, 'text-allow-overlap': true },
        paint: { 'text-color': '#FCC565', 'text-halo-color': '#04121A', 'text-halo-width': 2 } },
      { id: 'flights', type: 'symbol', source: 'flights', layout: { 'text-field': '✈', 'text-font': ['Noto Sans Regular'], 'text-size': 18, 'text-rotate': ['-', ['get', 'trk'], 45], 'text-rotation-alignment': 'map', 'text-allow-overlap': true },
        paint: { 'text-color': '#FFE36E', 'text-halo-color': '#04121A', 'text-halo-width': 1.5 } },
      { id: 'iss-dot', type: 'circle', source: 'iss', paint: { 'circle-radius': 9, 'circle-color': '#40E6FF', 'circle-stroke-color': '#fff', 'circle-stroke-width': 2, 'circle-blur': 0.15 } },
      { id: 'iss-label', type: 'symbol', source: 'iss', layout: { 'text-field': '🛰 ISS', 'text-font': ['Noto Sans Bold'], 'text-size': 13, 'text-offset': [0, 1.6], 'text-allow-overlap': true },
        paint: { 'text-color': '#9FF3FF', 'text-halo-color': '#04121A', 'text-halo-width': 2 } }
    ];
    st.layers = [L[0]].concat(lower, L.slice(1, firstLabel), mid, L.slice(firstLabel), top);
    // 3D buildings: height-graded (taller = brighter) instead of flat beige
    st.layers.forEach(function (l) {
      if (l.id === 'building-3d') { l.minzoom = 13.5; l.paint['fill-extrusion-color'] = ['interpolate', ['linear'], ['coalesce', ['get', 'render_height'], 6], 0, '#d8d2c8', 20, '#c9c3d6', 60, '#a7b8e8', 150, '#7fb2ff']; l.paint['fill-extrusion-opacity'] = 0.88; }
    });
    return st;
  }
  // style variants = paint overrides over the same layers (no setStyle → sources/data survive)
  var LAND = /^(park|landuse|landcover|aeroway_fill|road_area_pattern)/;
  function variant(name) {
    var o = {}; // id -> {paint:{}, vis}
    function set(id, k, v) { (o[id] = o[id] || { p: {} }).p[k] = v; }
    function vis(id, v) { (o[id] = o[id] || { p: {} }).v = v; }
    map.getStyle().layers.forEach(function (l) {
      var id = l.id; if (baseIds.indexOf(id) < 0) return;
      if (name === 'satellite') {
        if (l.type === 'fill' && id !== 'building' || id === 'natural_earth') vis(id, 'none');
        if (id === 'background') set(id, 'background-color', '#0b1d26');
        if (l.type === 'line' && /^(road|bridge|tunnel)/.test(id)) { if (/casing|hatching|path|service|minor/.test(id)) vis(id, 'none'); else set(id, 'line-opacity', 0.5); }
        if (id === 'building' || id === 'building-3d') vis(id, 'none');
        if (l.type === 'symbol') { set(id, 'text-color', '#ffffff'); set(id, 'text-halo-color', 'rgba(0,0,0,0.85)'); set(id, 'text-halo-width', 1.6); }
        if (/^boundary/.test(id)) set(id, 'line-color', '#FCC565');
      } else if (name === 'night' || name === 'holo') {
        var holo = name === 'holo';
        if (id === 'natural_earth') vis(id, 'none');
        if (id === 'background') set(id, 'background-color', holo ? '#001017' : '#0a0f16');
        if (id === 'water') set(id, 'fill-color', holo ? '#00060a' : '#05131f');
        if (l.type === 'fill' && LAND.test(id)) { set(id, 'fill-color', holo ? '#003040' : '#121a22'); set(id, 'fill-opacity', holo ? 0.35 : 0.6); }
        if (id === 'building') set(id, 'fill-color', holo ? '#0b4d5c' : '#1d2630');
        if (l.type === 'line' && /^(waterway)/.test(id)) set(id, 'line-color', holo ? '#06303c' : '#0d2638');
        if (l.type === 'line' && /^(road|bridge|tunnel)/.test(id)) { set(id, 'line-color', /casing/.test(id) ? (holo ? '#001017' : '#0a0f16') : (holo ? '#40E6FF' : '#E0A060')); set(id, 'line-opacity', /casing/.test(id) ? 1 : (holo ? 0.55 : 0.6)); }
        if (/^boundary/.test(id)) { set(id, 'line-color', holo ? '#40E6FF' : '#8aa0b0'); set(id, 'line-opacity', 0.9); }
        if (l.type === 'symbol') { set(id, 'text-color', holo ? '#9FF3FF' : '#E8E2D0'); set(id, 'text-halo-color', holo ? '#001017' : '#05080d'); }
        if (id === 'building-3d') set(id, 'fill-extrusion-color', holo
          ? ['interpolate', ['linear'], ['coalesce', ['get', 'render_height'], 6], 0, '#0b6f80', 60, '#40E6FF', 150, '#b8f7ff']
          : ['interpolate', ['linear'], ['coalesce', ['get', 'render_height'], 6], 0, '#3a3322', 30, '#8a6a2a', 80, '#FCC565', 160, '#fff1b8']);
        if (id === 'building-3d') set(id, 'fill-extrusion-opacity', holo ? 0.72 : 0.92);
      }
    });
    return o;
  }
  function getOrig(l, k) { var src = orig[l]; return src && src.p.hasOwnProperty(k) ? src.p[k] : undefined; }
  var applied = {};
  function setStyleVariant(name) {
    if (!map || !S.ready) { S.style = name; return; }
    // undo the previous variant
    Object.keys(applied).forEach(function (id) {
      var a = applied[id]; Object.keys(a.p).forEach(function (k) { try { map.setPaintProperty(id, k, getOrig(id, k)); } catch (e) { } });
      if (a.v) try { map.setLayoutProperty(id, 'visibility', orig[id].v || 'visible'); } catch (e) { }
    });
    applied = variant(name);
    Object.keys(applied).forEach(function (id) {
      var a = applied[id]; Object.keys(a.p).forEach(function (k) { try { map.setPaintProperty(id, k, a.p[k]); } catch (e) { } });
      if (a.v) try { map.setLayoutProperty(id, 'visibility', a.v); } catch (e) { }
    });
    S.style = name;
    if (name !== 'satellite') vis('building-3d', S.layers.buildings);
    vis('sat', name === 'satellite');
    vis('lights', name === 'night' || S.layers.nightlights);
    var sky = name === 'holo' ? { 'sky-color': '#00121a', 'horizon-color': '#40E6FF', 'fog-color': '#003040' } : name === 'night' ? { 'sky-color': '#02050a', 'horizon-color': '#1a2a44', 'fog-color': '#060b14' } : { 'sky-color': '#05121c', 'horizon-color': '#1b5c74', 'fog-color': '#0b2a38' };
    try { var cur = map.getSky() || {}; Object.keys(sky).forEach(function (k) { cur[k] = sky[k]; }); map.setSky(cur); } catch (e) { }
    document.querySelectorAll('#styles button').forEach(function (b) { b.classList.toggle('on', b.getAttribute('data-style') === name); });
    call('onState', JSON.stringify({ style: name, layers: S.layers }));
  }
  function vis(id, on) { try { map.setLayoutProperty(id, 'visibility', on ? 'visible' : 'none'); } catch (e) { } }

  // ------------------------------------------------------------------ layers
  function setLayer(k, on) {
    S.layers[k] = !!on;
    var cb = document.querySelector('[data-layer="' + k + '"]'); if (cb) cb.checked = !!on;
    if (!map || !S.ready) return;
    switch (k) {
      case 'buildings': vis('building-3d', on); break;
      case 'terrain':
        if (on && !S.layers.lite) { map.setTerrain({ source: 'dem', exaggeration: 1.4 }); vis('hillshade', true); if (map.getPitch() < 40) map.easeTo({ pitch: 60, duration: 900 }); }
        else { map.setTerrain(null); vis('hillshade', false); if (on) toast('⚡ Lite mode mein terrain band rehta hai'); }
        break;
      case 'daynight': vis('daynight', on); if (on) tickNight(); break;
      case 'nightlights': vis('lights', on || S.style === 'night'); break;
      case 'rain': if (on) loadRain(); else removeRain(); break;
      case 'iss': vis('iss-dot', on); vis('iss-label', on); vis('isstrack', on); break;
      case 'quakes': vis('quakes', on); break;
      case 'flights': vis('flights', on); break;
      case 'weather': vis('weather', on); break;
      case 'lite': applyLite(on); break;
    }
    call('onLayer', k, !!on);
    call('onState', JSON.stringify({ style: S.style, layers: S.layers }));
  }
  function applyLite(on) {
    map.setMaxPitch(on ? 60 : 85);
    if (on) { map.setTerrain(null); vis('hillshade', false); try { map.setLayerZoomRange('building-3d', 15, 24); } catch (e) { } }
    else { try { map.setLayerZoomRange('building-3d', 13.5, 24); } catch (e) { } if (S.layers.terrain) setLayer('terrain', true); }
  }
  function tickNight() { try { map.getSource('daynight').setData(nightPolygon(Date.now())); } catch (e) { } }
  function loadRain() {
    function add(host, path) {
      removeRain();
      map.addSource('rain', { type: 'raster', tiles: [host + path + '/256/{z}/{x}/{y}/2/1_1.png'], tileSize: 256, maxzoom: 7, attribution: ATTR.rain });
      map.addLayer({ id: 'rain', type: 'raster', source: 'rain', paint: { 'raster-opacity': 0.75 } }, 'daynight');
      toast('🌧️ Baarish radar (pichle 10 min) · RainViewer');
    }
    if (S.rainPath) return add(S.rainPath.host, S.rainPath.path);
    if (A) { call('needRain'); return; }
    fetch('https://api.rainviewer.com/public/weather-maps.json').then(function (r) { return r.json(); }).then(function (j) {
      var p = j.radar && j.radar.past && j.radar.past[j.radar.past.length - 1]; if (p) { S.rainPath = { host: j.host, path: p.path }; add(j.host, p.path); }
    }).catch(function () { toast('🌧️ Baarish data nahi mila'); });
  }
  function removeRain() { try { if (map.getLayer('rain')) map.removeLayer('rain'); if (map.getSource('rain')) map.removeSource('rain'); } catch (e) { } }

  // ------------------------------------------------------------------ camera
  function flyTo(lon, lat, zoom, pitch, bearing, ms) {
    map.flyTo({ center: [lon, lat], zoom: zoom == null ? 15.5 : zoom, pitch: pitch == null ? 60 : pitch, bearing: bearing == null ? -20 : bearing, duration: ms == null ? 3500 : ms, curve: 1.6, essential: true });
  }
  function globe() { map.flyTo({ center: [78.9, 21.5], zoom: 1.6, pitch: 0, bearing: 0, duration: 2500, essential: true }); }
  function placeMarker(p) {
    if (markers.place) markers.place.remove();
    var el = document.createElement('div'); el.className = 'mk-place';
    markers.place = new maplibregl.Marker({ element: el, anchor: 'bottom' }).setLngLat([p.lon, p.lat]).addTo(map);
  }
  function zoomFor(p) {
    var t = (p.type || '').toLowerCase();
    if (/country/.test(t)) return 4.2; if (/state/.test(t)) return 6; if (/city|county|district/.test(t)) return 11.5; if (/town|locality/.test(t)) return 13; return 16.2;
  }
  function showPlace(p, opts) {
    opts = opts || {};
    S.place = p; placeMarker(p);
    var z = p.zoom || zoomFor(p);
    if (!p.keep) flyTo(p.lon, p.lat, z, z >= 13 ? 62 : z >= 9 ? 45 : 0, z >= 13 ? -25 : 0, opts.ms);
    card('<h3>📍 ' + esc(p.name) + '</h3><div>' + esc(p.sub || '') + '</div>' +
      '<div class="row"><button data-act="routeto">🧭 Yahan ka rasta</button>' + (p.keep ? '<button data-act="home">🏠 Ghar save karo</button>' : '') + '<button data-act="sat">🛰️ Satellite</button><button data-act="tilt">🏙️ 3D</button><button data-act="share">📤 Share</button></div>');
    call('onPlace', JSON.stringify(p));
  }
  function esc(s) { return String(s == null ? '' : s).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
  function card(h) { var c = $('card'); c.innerHTML = '<button class="x" style="float:right" data-act="close">✕</button>' + h; c.classList.remove('hidden'); }

  // ------------------------------------------------------------------ search (Android does it with a proper User-Agent; browser fallback for tests)
  function photonParse(j) {
    return (j.features || []).map(function (f) {
      var p = f.properties || {}, c = f.geometry.coordinates;
      var sub = [p.street && (p.housenumber ? p.housenumber + ' ' : '') + p.street, p.district, p.city, p.state, p.country].filter(function (x, i, a) { return x && x !== p.name && a.indexOf(x) === i; }).join(', ');
      return { name: p.name || p.street || p.city || '?', sub: sub, lat: c[1], lon: c[0], type: p.type || p.osm_value || '', src: 'photon' };
    });
  }
  function search(q, cb) {
    var id = ++S.rid; S.reqs[id] = cb;
    var c = map.getCenter();
    if (A && A.search) { A.search(id, q, c.lat, c.lng); return; }
    var u = 'https://photon.komoot.io/api/?limit=6&q=' + encodeURIComponent(q) + '&lat=' + c.lat.toFixed(3) + '&lon=' + c.lng.toFixed(3) + (map.getZoom() > 9 ? '&zoom=12&location_bias_scale=0.2' : '');
    fetch(u).then(function (r) { return r.json(); }).then(function (j) { E.searchResult(id, JSON.stringify(photonParse(j))); }).catch(function () { E.searchResult(id, '[]'); });
  }
  function renderResults(list) {
    var box = $('results'); box.innerHTML = '';
    if (!list.length) { box.innerHTML = '<div class="r">Kuch nahi mila — dusre shabd try karo</div>'; box.style.display = 'block'; return; }
    list.forEach(function (p) {
      var d = document.createElement('div'); d.className = 'r'; d.innerHTML = esc(p.name) + '<small>' + esc(p.sub) + '</small>';
      d.onclick = function () { box.style.display = 'none'; $('q').value = p.name; $('q').blur(); showPlace(p); };
      box.appendChild(d);
    });
    box.style.display = 'block';
  }

  // ------------------------------------------------------------------ routes
  function osrmParse(j, mode) {
    var r = j.routes && j.routes[0]; if (!r) return null;
    var steps = [];
    (r.legs || []).forEach(function (l) { (l.steps || []).forEach(function (s) { var m = s.maneuver || {}; steps.push({ t: (m.type || '') + (m.modifier ? ' ' + m.modifier : ''), n: s.name || '', d: s.distance }); }); });
    return { mode: mode, distanceM: r.distance, durationS: r.duration, coords: r.geometry.coordinates, steps: steps };
  }
  function routeUrl(mode, a, b) {
    var pts = a.lon.toFixed(5) + ',' + a.lat.toFixed(5) + ';' + b.lon.toFixed(5) + ',' + b.lat.toFixed(5);
    var base = mode === 'car' ? 'https://router.project-osrm.org/route/v1/driving/' : 'https://routing.openstreetmap.de/routed-' + mode + '/route/v1/driving/';
    return base + pts + '?overview=full&geometries=geojson&steps=true';
  }
  function route(a, b, mode) {
    var id = ++S.rid;
    S.reqs[id] = function (r) { showRoute(r, a, b); };
    if (A && A.route) { A.route(id, JSON.stringify(a), JSON.stringify(b), mode); return; }
    fetch(routeUrl(mode, a, b)).then(function (r) { return r.json(); }).then(function (j) { E.routeResult(id, JSON.stringify(osrmParse(j, mode))); }).catch(function () { E.routeResult(id, 'null'); });
  }
  function fmtDist(m) { return m >= 1000 ? (m / 1000).toFixed(m >= 10000 ? 0 : 1) + ' km' : Math.round(m / 10) * 10 + ' m'; }
  function fmtDur(s) { var m = Math.round(s / 60); return m >= 60 ? Math.floor(m / 60) + ' ghante ' + (m % 60) + ' min' : Math.max(1, m) + ' min'; }
  var MODE = { car: '🚗 Car', bike: '🚲 Cycle', foot: '🚶 Paidal' };
  function stepText(s) {
    var t = s.t, n = s.n ? ' — ' + s.n : '';
    var w = /depart/.test(t) ? 'Shuru' : /arrive/.test(t) ? 'Pahunch gaye' : /left/.test(t) ? (/slight/.test(t) ? 'Halka left' : 'Left') : /right/.test(t) ? (/slight/.test(t) ? 'Halka right' : 'Right') : /roundabout|rotary/.test(t) ? 'Gol chakkar' : /uturn/.test(t) ? 'U-turn' : 'Seedha';
    return w + n + (s.d > 0 ? ' (' + fmtDist(s.d) + ')' : '');
  }
  function showRoute(r, a, b) {
    if (!r || !r.coords || r.coords.length < 2) { toast('🧭 Rasta nahi mila (server busy ya jagah galat)'); return; }
    S.route = r;
    map.getSource('route').setData({ type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: r.coords } });
    var minx = 999, miny = 999, maxx = -999, maxy = -999;
    r.coords.forEach(function (c) { minx = Math.min(minx, c[0]); maxx = Math.max(maxx, c[0]); miny = Math.min(miny, c[1]); maxy = Math.max(maxy, c[1]); });
    if (b) { placeMarker(b); }
    if (markers.start) markers.start.remove();
    var se = document.createElement('div'); se.className = 'mk-start'; markers.start = new maplibregl.Marker({ element: se }).setLngLat(r.coords[0]).addTo(map);
    var all = r.steps || [], steps = all.slice(0, 4).map(function (s) { return '<li>' + esc(stepText(s)) + '</li>'; }).join('') + (all.length > 4 ? '<li class="more">… aur ' + (all.length - 4) + ' mod (tap karke dekho)</li>' : '');
    card('<h3>' + (MODE[r.mode] || '🧭') + ' · ' + esc((a && a.name) || 'Yahan') + ' → ' + esc((b && b.name) || '') + '</h3>' +
      '<div class="big">' + fmtDur(r.durationS) + ' · ' + fmtDist(r.distanceM) + '</div><div style="font-size:11px;color:#7FB8C2">Bina traffic ka time · ' + ATTR.route + '</div>' +
      '<div class="row"><button data-act="mode-car">🚗</button><button data-act="mode-bike">🚲</button><button data-act="mode-foot">🚶</button><button data-act="gmaps">▶️ Google Maps mein chalo</button></div><ol id="steps">' + steps + '</ol>');
    S.routeSteps = all;
    var pb = Math.min(window.innerHeight * 0.5, $('card').offsetHeight + 40);
    map.fitBounds([[minx, miny], [maxx, maxy]], { padding: { top: 150, bottom: pb, left: 50, right: 70 }, pitch: 40, bearing: -10, duration: 2500 });
    call('onRoute', JSON.stringify({ mode: r.mode, distanceM: r.distanceM, durationS: r.durationS }));
    if (S.pendingFly) { S.pendingFly = false; if (!S.layers.terrain) setLayer('terrain', true); setTimeout(function () { flyRoute(r.coords, 25); }, 2600); }   // v1.62 "rasta 3D mein"
  }

  // ------------------------------------------------------------------ live layers fed by Android (or tests)
  function fc(list, f) { return { type: 'FeatureCollection', features: list.map(function (x) { return { type: 'Feature', properties: f ? f(x) : x, geometry: { type: 'Point', coordinates: [x.lon, x.lat] } }; }) }; }
  function setIss(o) {
    if (typeof o === 'string') o = JSON.parse(o);
    map.getSource('iss').setData(fc([o], function (x) { return { id: 'iss', alt: x.alt, vel: x.vel }; }));
    if (o.track && o.track.length > 1) {
      // split at the antimeridian so the line does not cross the whole map
      var segs = [], cur = [];
      o.track.forEach(function (p, i) { if (i && Math.abs(p[0] - o.track[i - 1][0]) > 180) { segs.push(cur); cur = []; } cur.push(p); }); segs.push(cur);
      map.getSource('isstrack').setData({ type: 'Feature', properties: {}, geometry: { type: 'MultiLineString', coordinates: segs.filter(function (s) { return s.length > 1; }) } });
    }
    S.iss = o;
  }


  // ------------------------------------------------------------------ v1.62 trip → own 3D map: route + day stops + terrain + fly-through
  function bearingOf(a, b) {
    var r = Math.PI / 180, y = Math.sin((b[0] - a[0]) * r) * Math.cos(b[1] * r);
    var x = Math.cos(a[1] * r) * Math.sin(b[1] * r) - Math.sin(a[1] * r) * Math.cos(b[1] * r) * Math.cos((b[0] - a[0]) * r);
    return (Math.atan2(y, x) / r + 360) % 360;
  }
  function kmBetween(a, b) {
    var r = Math.PI / 180, dLat = (b[1] - a[1]) * r, dLon = (b[0] - a[0]) * r;
    var h = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(a[1] * r) * Math.cos(b[1] * r) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
    return 12742 * Math.asin(Math.sqrt(h));
  }
  /** Evenly spaced points along the line (≈ n of them) — the camera path of the fly-through. */
  function samplePath(coords, n) {
    var total = 0, seg = [];
    for (var i = 1; i < coords.length; i++) { var d = kmBetween(coords[i - 1], coords[i]); seg.push(d); total += d; }
    if (total <= 0) return [coords[0]];
    var step = total / n, out = [coords[0]], acc = 0, next = step;
    for (var j = 1; j < coords.length; j++) {
      acc += seg[j - 1];
      while (acc >= next && out.length < n) { out.push(coords[j]); next += step; }
    }
    out.push(coords[coords.length - 1]);
    return out;
  }
  function clearStops() { (markers.stops || []).forEach(function (m) { m.remove(); }); markers.stops = []; }
  function fitTrip(coords, ms) {
    var minx = 999, miny = 999, maxx = -999, maxy = -999;
    coords.forEach(function (c) { minx = Math.min(minx, c[0]); maxx = Math.max(maxx, c[0]); miny = Math.min(miny, c[1]); maxy = Math.max(maxy, c[1]); });
    var pb = Math.min(window.innerHeight * 0.45, ($('card').offsetHeight || 120) + 40);
    map.fitBounds([[minx, miny], [maxx, maxy]], { padding: { top: 140, bottom: pb, left: 50, right: 60 }, pitch: 60, bearing: -15, duration: ms == null ? 2500 : ms });
  }
  /** ~25 s camera flight along the route: tilted, heading along the road, terrain on. Stops itself on a touch. */
  function flyRoute(coords, secs) {
    if (!coords || coords.length < 2) return;
    S.flyId = (S.flyId || 0) + 1; var id = S.flyId;
    var lite = S.layers.lite, pts = samplePath(coords, lite ? 12 : 26), per = Math.max(450, Math.round((secs || 25) * 1000 / pts.length));
    var total = 0; for (var i = 1; i < coords.length; i++) total += kmBetween(coords[i - 1], coords[i]);
    var zoom = total > 600 ? 8.6 : total > 250 ? 9.6 : total > 80 ? 10.8 : 12.2;
    var k = 0;
    function stepFly() {
      if (id !== S.flyId) return;
      if (k >= pts.length - 1) { S.flying = false; fitTrip(coords, 2500); call('onStatus', 'fly-done'); return; }
      var a = pts[k], b = pts[Math.min(k + 1, pts.length - 1)];
      map.easeTo({ center: b, bearing: bearingOf(a, b), pitch: lite ? 50 : 68, zoom: zoom, duration: per, easing: function (t) { return t; }, essential: true });
      k++; setTimeout(stepFly, per);
    }
    S.flying = true; try { map.once('dragstart', stopFly); } catch (e) { }
    map.jumpTo({ center: pts[0], zoom: zoom, pitch: lite ? 50 : 68, bearing: bearingOf(pts[0], pts[1]) });
    setTimeout(stepFly, 300);
  }
  function stopFly() { S.flyId = (S.flyId || 0) + 1; S.flying = false; }
  /** One trip from the planner: line [[lat,lon]…], stops [{lat,lon,label,name,cls}], summary words. */
  function showTrip(t) {
    var coords = (t.line || []).map(function (p) { return [p[1], p[0]]; });
    if (coords.length < 2 && t.stops && t.stops.length >= 2) coords = t.stops.map(function (s) { return [s.lon, s.lat]; });
    if (coords.length < 2) { toast('🧭 Rasta nahi mila'); return; }
    S.trip = { coords: coords };
    map.getSource('route').setData({ type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: coords } });
    clearStops(); if (markers.start) markers.start.remove(); if (markers.place) markers.place.remove();
    (t.stops || []).forEach(function (s) {
      var el = document.createElement('div'); el.className = 'mk-stop' + (s.cls ? ' ' + s.cls : ''); el.textContent = s.label || '';
      el.title = s.name || '';
      markers.stops.push(new maplibregl.Marker({ element: el, anchor: 'center' }).setLngLat([s.lon, s.lat]).setPopup(new maplibregl.Popup({ offset: 14, closeButton: false }).setText(s.name || '')).addTo(map));
    });
    if (!S.layers.terrain) setLayer('terrain', true);
    if (!S.layers.buildings) setLayer('buildings', true);
    var days = (t.days || []).map(function (d) { return '<li>' + esc(d) + '</li>'; }).join('');
    card('<h3>🧭 ' + esc(t.title || 'Trip') + '</h3><div class="big">' + esc(t.summary || '') + '</div>' +
      '<div class="row"><button data-act="fly">▶️ 3D safar</button><button data-act="tripfit">🗺️ Poora rasta</button><button data-act="gmaps">🧭 Google Maps</button></div>' +
      (days ? '<ol id="steps">' + days + '</ol>' : '') + '<div style="font-size:11px;color:#7FB8C2">' + ATTR.route + ' · ' + (ATTR.dem || '') + '</div>');
    S.route = { coords: coords, mode: t.mode || 'car' }; S.routeSteps = null;
    fitTrip(coords, 2200);
    if (t.fly !== false) setTimeout(function () { flyRoute(coords, t.secs || 25); }, 2600);
    call('onRoute', JSON.stringify({ mode: 'trip', distanceM: (t.km || 0) * 1000, durationS: (t.hours || 0) * 3600 }));
  }

  // ------------------------------------------------------------------ public API (Android → JS)
  var E = window.E = {
    sun: sun, nightPolygon: nightPolygon,
    setStyle: function (n) { setStyleVariant(n); },
    setLayer: function (k, on) { setLayer(k, on); },
    flyTo: function (lon, lat, z, p, b, ms) { flyTo(lon, lat, z, p, b, ms); },
    globe: globe,
    tilt: function (on) { map.easeTo({ pitch: on ? 65 : 0, bearing: on ? -25 : 0, duration: 1200 }); },
    showPlace: function (p, ms) { showPlace(typeof p === 'string' ? JSON.parse(p) : p, { ms: ms }); },
    showTrip: function (t) { showTrip(typeof t === 'string' ? JSON.parse(t) : t); },
    flyRoute: function (secs) { if (S.trip) flyRoute(S.trip.coords, secs); },
    fly3d: function () { S.pendingFly = true; if (S.route && S.route.coords && S.route.coords.length > 1) { S.pendingFly = false; var c = S.route.coords; if (!S.layers.terrain) setLayer('terrain', true); setTimeout(function () { flyRoute(c, 25); }, 2600); } },
    stopFly: stopFly,
    showRoute: function (r, a, b) { showRoute(typeof r === 'string' ? JSON.parse(r) : r, a && (typeof a === 'string' ? JSON.parse(a) : a), b && (typeof b === 'string' ? JSON.parse(b) : b)); },
    searchResult: function (id, json) { var cb = S.reqs[id]; delete S.reqs[id]; if (cb) cb(JSON.parse(json || '[]')); },
    routeResult: function (id, json) { var cb = S.reqs[id]; delete S.reqs[id]; if (cb) cb(JSON.parse(json || 'null')); },
    search: function (q) { $('q').value = q; search(q, function (l) { if (l.length) showPlace(l[0]); else toast('"' + q + '" nahi mila'); }); },
    route: function (a, b, mode) { route(a, b, mode || S.mode); },
    setMe: function (lon, lat) { S.me = { lon: lon, lat: lat, name: 'Meri location' }; if (markers.me) markers.me.remove(); var el = document.createElement('div'); el.className = 'mk-me'; markers.me = new maplibregl.Marker({ element: el }).setLngLat([lon, lat]).addTo(map); },
    setIss: setIss,
    setQuakes: function (l) { map.getSource('quakes').setData(fc(typeof l === 'string' ? JSON.parse(l) : l)); },
    setFlights: function (l) { map.getSource('flights').setData(fc(typeof l === 'string' ? JSON.parse(l) : l)); },
    setWeather: function (l) { map.getSource('weather').setData(fc(typeof l === 'string' ? JSON.parse(l) : l)); },
    setRain: function (host, path) { S.rainPath = { host: host, path: path }; if (S.layers.rain) loadRain(); },
    setDayNight: function (g) { map.getSource('daynight').setData(typeof g === 'string' ? JSON.parse(g) : g); },
    state: function () { var c = map.getCenter(); return JSON.stringify({ style: S.style, layers: S.layers, zoom: map.getZoom(), pitch: map.getPitch(), bearing: map.getBearing(), lon: c.lng, lat: c.lat, terrain: !!map.getTerrain(), projection: (map.getProjection() || {}).type, ready: S.ready, tilesLoaded: map.areTilesLoaded() }); },
    help: function () { $('help').classList.remove('hidden'); },
    toast: function (t, ms) { toast(t, ms); },
    focusSearch: function () { try { $('q').focus(); } catch (e) {} },
    closeCard: function () { $('card').classList.add('hidden'); }
  };

  // ------------------------------------------------------------------ UI wiring
  function ui() {
    var qt;
    $('q').addEventListener('input', function () {   // Photon is fine with search-as-you-type (debounced); Nominatim is only used on Enter, never per key
      clearTimeout(qt); var v = this.value.trim(); if (v.length < 3) { $('results').style.display = 'none'; return; }
      qt = setTimeout(function () { search(v, renderResults); }, 450);
    });
    $('q').addEventListener('keydown', function (e) { if (e.key === 'Enter') { clearTimeout(qt); var v = this.value.trim(); if (v) { if (A && A.submit) A.submit(v); else search(v, renderResults); } } });
    $('mic').onclick = function () { call('mic'); };
    document.querySelectorAll('#styles button').forEach(function (b) { b.onclick = function () { setStyleVariant(b.getAttribute('data-style')); }; });
    document.querySelectorAll('[data-layer]').forEach(function (cb) { cb.onchange = function () { setLayer(cb.getAttribute('data-layer'), cb.checked); }; });
    document.querySelectorAll('[data-close]').forEach(function (b) { b.onclick = function () { $(b.getAttribute('data-close')).classList.add('hidden'); }; });
    function panel(id) { ['layers', 'routep', 'help'].forEach(function (p) { if (p !== id) $(p).classList.add('hidden'); }); $(id).classList.toggle('hidden'); }
    $('blayers').onclick = function () { panel('layers'); };
    $('broute').onclick = function () { panel('routep'); };
    $('bhelp').onclick = function () { panel('help'); };
    $('b3d').onclick = function () { var on = map.getPitch() < 20; E.tilt(on); };
    $('bcompass').onclick = function () { map.easeTo({ bearing: 0, pitch: 0, duration: 800 }); };
    $('bglobe').onclick = globe;
    $('bme').onclick = function () { if (S.me) flyTo(S.me.lon, S.me.lat, 15, 55, 0); else { call('needLocation'); toast('📍 Location dhoondh raha hoon…'); } };
    $('bclassic').onclick = function () { call('openClassic'); };
    document.querySelectorAll('#modes button').forEach(function (b) { b.onclick = function () { S.mode = b.getAttribute('data-mode'); document.querySelectorAll('#modes button').forEach(function (x) { x.classList.toggle('on', x === b); }); }; });
    $('rgo').onclick = function () {
      var f = $('rfrom').value.trim(), t = $('rto').value.trim(); if (!t) { toast('Kahan tak jaana hai?'); return; }
      if (A && A.routeWords) { A.routeWords(f, t, S.mode); $('routep').classList.add('hidden'); return; }
      var from = S.me; var go = function (a) { search(t, function (l) { if (!l.length) return toast('"' + t + '" nahi mila'); route(a, l[0], S.mode); }); };
      if (f) search(f, function (l) { if (!l.length) return toast('"' + f + '" nahi mila'); go(l[0]); }); else if (from) go(from); else toast('📍 Pehle location do ya "kahan se" likho');
      $('routep').classList.add('hidden');
    };
    $('card').addEventListener('click', function (e) {
      if (e.target.classList && e.target.classList.contains('more') && S.routeSteps) { $('steps').innerHTML = S.routeSteps.map(function (s) { return '<li>' + esc(stepText(s)) + '</li>'; }).join(''); return; }
      var a = e.target.getAttribute && e.target.getAttribute('data-act'); if (!a) return;
      if (a === 'close') E.closeCard();
      else if (a === 'routeto' && S.place) { if (S.me) route(S.me, S.place, S.mode); else if (A) A.routeWords('', S.place.name, S.mode); else toast('📍 Pehle location do'); }
      else if (a === 'sat') setStyleVariant('satellite');
      else if (a === 'home' && S.place) { call('saveHome', S.place.lat, S.place.lon); toast('🏠 Ghar save ho gaya — ab bolo "ghar se station ka rasta"'); }
      else if (a === 'tilt') E.tilt(true);
      else if (a === 'fly' && S.trip) flyRoute(S.trip.coords, 25);
      else if (a === 'tripfit' && S.trip) { stopFly(); fitTrip(S.trip.coords, 1500); }
      else if (a === 'share' && S.place) call('share', S.place.name, S.place.lat, S.place.lon);
      else if (/^mode-/.test(a) && S.route) { S.mode = a.slice(5); var c = S.route.coords; route({ lon: c[0][0], lat: c[0][1], name: '' }, { lon: c[c.length - 1][0], lat: c[c.length - 1][1], name: S.place ? S.place.name : '' }, S.mode); }
      else if (a === 'gmaps' && S.route) { var e2 = S.route.coords[S.route.coords.length - 1]; call('navigate', e2[1], e2[0], S.route.mode); }
    });
  }

  function start(opts) {
    opts = opts || {};
    if (map) {   // already auto-started (Android's queued E.start arrives after onReady) → just apply the saved config
      if (opts.lite) setLayer('lite', true);
      if (opts.style) setStyleVariant(opts.style);
      if (opts.center) map.jumpTo({ center: opts.center, zoom: opts.zoom == null ? map.getZoom() : opts.zoom });
      return;
    }
    if (opts.lite) S.layers.lite = true;
    var base = window.__LIBERTY__;
    var go = function (b) {
      var st = buildStyle(b);
      st.layers.forEach(function (l) { if (b.layers.some(function (x) { return x.id === l.id; })) { baseIds.push(l.id); orig[l.id] = { p: JSON.parse(JSON.stringify(l.paint || {})), v: (l.layout || {}).visibility }; } });
      var probe = document.createElement('canvas');
      if (!(probe.getContext('webgl2') || probe.getContext('webgl'))) {
        document.body.innerHTML = '<div style="color:#9FF3FF;padding:40px 20px;font:16px sans-serif;text-align:center">🌏 Is phone ka browser engine 3D map (WebGL) nahi chala pa raha.<br><br><button onclick="JEarth.openClassic()" style="padding:12px;border-radius:12px;background:#FA963D;border:0;font-weight:bold">💠 Purana holographic globe kholo</button><br><br><small>Play Store se "Android System WebView" update karke dobara try karo.</small></div>';
        status('no webgl'); return;
      }
      map = window.__map = new maplibregl.Map({
        container: 'map', style: st, center: opts.center || [78.9, 21.5], zoom: opts.zoom == null ? 1.6 : opts.zoom, pitch: 0, maxPitch: S.layers.lite ? 60 : 85,
        attributionControl: { compact: true }, canvasContextAttributes: { antialias: !S.layers.lite, preserveDrawingBuffer: !!opts.capture }, fadeDuration: 150
      });
      map.on('load', function () {
        S.ready = true;
        Object.keys(S.layers).forEach(function (k) { if (k !== 'lite') setLayer(k, S.layers[k]); });
        if (S.layers.lite) applyLite(true);
        setStyleVariant(opts.style || S.style);
        tickNight(); setInterval(function () { if (S.layers.daynight) tickNight(); }, 60000);
        call('onReady'); window.__earthReady = true;
      });
      map.on('rotate', function () { $('needle').style.transform = 'rotate(' + (-map.getBearing()) + 'deg)'; });
      map.on('pitch', function () { $('b3d').classList.toggle('on', map.getPitch() > 20); });
      map.on('click', function (e) {
        var f = map.queryRenderedFeatures(e.point, { layers: ['iss-dot', 'quakes', 'flights', 'weather'].filter(function (l) { return map.getLayer(l); }) })[0];
        if (f) call('onTap', f.layer.id, JSON.stringify(f.properties));
      });
      var lp; map.on('touchstart', function (e) { clearTimeout(lp); lp = setTimeout(function () { call('onLongPress', e.lngLat.lat, e.lngLat.lng); }, 650); });
      ['touchend', 'touchmove', 'movestart'].forEach(function (ev) { map.on(ev, function () { clearTimeout(lp); }); });
      map.on('error', function (e) { status('map error: ' + (e && e.error && e.error.message || '?')); });
      ui();
    };
    if (base) go(base); else fetch('liberty.json').then(function (r) { return r.json(); }).then(go);
  }
  E.start = start;
  // Android calls E.start(opts) after the page loads; the browser harness may too. Auto-start if nobody does within 300 ms.
  setTimeout(function () { if (!map) start(window.__EARTH_OPTS__ || {}); }, 300);
})();
