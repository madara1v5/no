/* Shared helpers for the main screen and the floating prompt. */
var UI = (function () {
  'use strict';
  var ICONS = {
    tune: '<path d="M4 6h9M19 6h1M4 12h3M13 12h7M4 18h11M20 18h0"/><circle cx="16" cy="6" r="2.2"/><circle cx="10" cy="12" r="2.2"/><circle cx="17.5" cy="18" r="2.2"/>',
    plus: '<path d="M12 5v14M5 12h14"/>',
    send: '<path d="M12 19V5M5.5 11.5L12 5l6.5 6.5"/>',
    mic: '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21"/>',
    stop: '<rect x="6.5" y="6.5" width="11" height="11" rx="2.2" fill="currentColor" stroke="none"/>',
    check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
    into: '<path d="M14.5 6l-6 6 6 6"/>',
    back: '<path d="M9.5 6l6 6-6 6"/>',
    close: '<path d="M6 6l12 12M18 6L6 18"/>'
  };

  function icon(name) {
    var s = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    s.setAttribute('viewBox', '0 0 24 24');
    s.setAttribute('fill', 'none');
    s.setAttribute('stroke', 'currentColor');
    s.setAttribute('stroke-width', '1.9');
    s.setAttribute('stroke-linecap', 'round');
    s.setAttribute('stroke-linejoin', 'round');
    s.setAttribute('aria-hidden', 'true');
    s.innerHTML = ICONS[name] || '';
    return s;
  }

  /* h('div', {class:'x', onclick:fn}, [child, 'text']) */
  function h(tag, attrs, kids) {
    var e = document.createElement(tag), k;
    if (attrs) {
      for (k in attrs) {
        if (!Object.prototype.hasOwnProperty.call(attrs, k)) continue;
        var v = attrs[k];
        if (v === null || v === undefined || v === false) continue;
        if (k === 'class') e.className = v;
        else if (k === 'text') e.textContent = v;
        else if (k.indexOf('on') === 0 && typeof v === 'function') e.addEventListener(k.slice(2), v);
        else if (k === 'value' || k === 'checked' || k === 'disabled' || k === 'hidden') e[k] = v;
        else e.setAttribute(k, v === true ? '' : v);
      }
    }
    add(e, kids);
    return e;
  }

  function add(e, kids) {
    if (kids === null || kids === undefined || kids === false) return;
    if (Array.isArray(kids)) { for (var i = 0; i < kids.length; i++) add(e, kids[i]); return; }
    e.appendChild(typeof kids === 'string' || typeof kids === 'number' ? document.createTextNode(String(kids)) : kids);
  }

  function clear(e) { while (e.firstChild) e.removeChild(e.firstChild); }

  /* Applies theme, accent and font size. Returns true when the result is dark. */
  function look(settings, systemDark) {
    var root = document.documentElement, s = settings || {};
    var dark = s.theme === 'dark' || (s.theme !== 'light' && !!systemDark);
    root.setAttribute('data-theme', dark ? 'dark' : 'light');
    root.setAttribute('data-accent', s.accent || 'cobalt');
    root.setAttribute('data-font', s.fontScale || 'm');
    return dark;
  }

  /* Calls a method of the Android bridge. Called directly (not through apply) so the bridge keeps its receiver. */
  function call(name, a, b) {
    var n = window.Native;
    if (!n || typeof n[name] !== 'function') return undefined;
    try {
      if (arguments.length <= 1) return n[name]();
      if (arguments.length === 2) return n[name](a);
      return n[name](a, b);
    } catch (e) { return undefined; }
  }

  function json(text, fallback) {
    try { return JSON.parse(text); } catch (e) { return fallback; }
  }

  return { icon: icon, h: h, add: add, clear: clear, look: look, call: call, json: json };
})();
