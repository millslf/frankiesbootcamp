// Installable app: registers the service worker and offers "Install app" (Android/desktop Chrome: the real install prompt;
// iPhone/iPad: the Add to Home Screen steps, because Safari has no install prompt).
(function () {
  'use strict';
  var script = document.currentScript;
  var base = script && script.src ? script.src.replace(/script\/pwa\.js.*$/, '') : '/';

  if ('serviceWorker' in navigator) {
    window.addEventListener('load', function () {
      navigator.serviceWorker.register(base + 'sw.js', { scope: base }).catch(function () { /* the site works without it */ });
    });
  }

  var standalone = (window.matchMedia && window.matchMedia('(display-mode: standalone)').matches) || window.navigator.standalone === true;
  if (standalone) { return; }

  var ua = navigator.userAgent || '';
  var isIos = /iphone|ipad|ipod/i.test(ua) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  var deferred = null;
  var DISMISSED = 'fbc-install-dismissed';

  function canInstall() { return !!deferred || isIos; }

  function showIosSteps() {
    window.alert('To install: tap the Share button in Safari, then "Add to Home Screen".');
  }

  function install() {
    if (deferred) {
      deferred.prompt();
      deferred.userChoice.then(function () { deferred = null; refresh(); });
    } else if (isIos) {
      showIosSteps();
    }
  }

  function refresh() {
    var button = document.getElementById('installAppBtn');
    if (button) { button.classList.toggle('d-none', !canInstall()); }
    var banner = document.getElementById('installAppBanner');
    if (banner && !canInstall()) { banner.remove(); }
    if (!banner && canInstall() && inApp() && !dismissed()) { buildBanner(); }
  }

  function inApp() { return location.pathname.indexOf('/app/') !== -1 || /\/app$/.test(location.pathname); }
  function dismissed() { try { return localStorage.getItem(DISMISSED) === '1'; } catch (e) { return false; } }

  function buildBanner() {
    if (!document.body) { return; }
    var banner = document.createElement('div');
    banner.id = 'installAppBanner';
    banner.className = 'alert alert-primary shadow d-flex align-items-center justify-content-between gap-2 py-2 mb-0';
    banner.setAttribute('role', 'region');
    banner.setAttribute('aria-label', 'Install the app');
    banner.style.cssText = 'position:fixed;left:12px;right:12px;bottom:76px;z-index:1080;';
    var text = document.createElement('span');
    text.className = 'small';
    text.textContent = 'Add Frankies Bootcamp to your home screen.';
    var actions = document.createElement('span');
    actions.className = 'd-flex gap-1 flex-shrink-0';
    var go = document.createElement('button');
    go.type = 'button';
    go.className = 'btn btn-sm btn-primary';
    go.textContent = 'Install';
    go.addEventListener('click', install);
    var close = document.createElement('button');
    close.type = 'button';
    close.className = 'btn btn-sm btn-outline-secondary';
    close.setAttribute('aria-label', 'Not now');
    close.textContent = '×';
    close.addEventListener('click', function () {
      try { localStorage.setItem(DISMISSED, '1'); } catch (e) { /* ignore */ }
      banner.remove();
    });
    actions.append(go, close);
    banner.append(text, actions);
    document.body.appendChild(banner);
  }

  window.addEventListener('beforeinstallprompt', function (event) {
    event.preventDefault();
    deferred = event;
    refresh();
  });
  window.addEventListener('appinstalled', function () {
    deferred = null;
    var banner = document.getElementById('installAppBanner');
    if (banner) { banner.remove(); }
    var button = document.getElementById('installAppBtn');
    if (button) { button.classList.add('d-none'); }
  });

  document.addEventListener('click', function (event) {
    var target = event.target.closest && event.target.closest('#installAppBtn');
    if (target) { event.preventDefault(); install(); }
  });
  document.addEventListener('DOMContentLoaded', refresh);
})();
