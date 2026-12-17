/* Floating sheet shown over other apps: a quick command, a question from the assistant, or a yes/no. */
(function () {
  'use strict';
  var h = UI.h, icon = UI.icon, call = UI.call;
  var init = UI.json(call('init'), null) || { mode: 'command', text: '', settings: {}, systemDark: false, ready: true, problem: '', voice: false };
  UI.look(init.settings, init.systemDark);
  var app = document.getElementById('app');
  var input = null, sendBtn = null, box;

  function submit(v) { call('submit', v); }
  function cancel() { call('cancel'); }

  function composer(placeholder) {
    input = h('textarea', { rows: '1', placeholder: placeholder, oninput: grow });
    sendBtn = h('button', { class: 'send', 'aria-label': 'إرسال', disabled: true, onclick: function () {
      var t = input.value.trim();
      if (t) submit(t);
    } }, icon('send'));
    return h('div', { class: 'composer' }, [
      init.voice ? h('button', { class: 'iconbtn', 'aria-label': 'إدخال صوتي', onclick: function () { call('voice'); } }, icon('mic')) : null,
      input, sendBtn
    ]);
  }

  function grow() {
    input.style.height = 'auto';
    input.style.height = Math.min(input.scrollHeight, 130) + 'px';
    sendBtn.disabled = !input.value.trim();
  }

  if (init.mode === 'confirm') {
    box = h('div', { class: 'sheet', role: 'dialog' }, [
      h('h3', { text: 'موافقتك مطلوبة' }),
      h('p', { class: 'ask-text', dir: 'auto', style: 'margin-top:.6rem', text: init.text }),
      h('div', { class: 'acts' }, [
        h('button', { class: 'btn', text: 'نعم، نفّذ', onclick: function () { submit('yes'); } }),
        h('button', { class: 'btn quiet', text: 'لا', onclick: function () { submit('no'); } })
      ]),
      h('div', { class: 'tools' }, [h('span'), h('button', { class: 'link', text: 'أوقف المهمة كلها', onclick: function () { call('stopTask'); } })])
    ]);
  } else if (init.mode === 'ask') {
    box = h('div', { class: 'sheet', role: 'dialog' }, [
      h('h3', { text: 'المساعد يسألك' }),
      h('p', { class: 'ask-text', dir: 'auto', style: 'margin-top:.6rem', text: init.text }),
      composer('اكتب ردّك…'),
      h('div', { class: 'tools' }, [h('span'), h('button', { class: 'link', text: 'أوقف المهمة كلها', onclick: function () { call('stopTask'); } })])
    ]);
  } else if (!init.ready) {
    box = h('div', { class: 'sheet', role: 'dialog' }, [
      h('h3', { text: 'المساعد غير جاهز بعد' }),
      h('p', { class: 'sub', text: init.problem || 'أكمل الإعداد من التطبيق أولاً.' }),
      h('div', { class: 'acts' }, [
        h('button', { class: 'btn', text: 'افتح التطبيق', onclick: function () { call('openApp'); } }),
        h('button', { class: 'btn quiet', text: 'إغلاق', onclick: cancel })
      ])
    ]);
  } else {
    box = h('div', { class: 'sheet', role: 'dialog' }, [
      h('h3', { text: 'ماذا تريد أن أفعل؟' }),
      h('p', { class: 'sub', text: 'سأبدأ من الشاشة التي أمامك الآن.' }),
      composer('اكتب أمرك…'),
      h('div', { class: 'tools' }, [h('span'), h('button', { class: 'link', text: 'افتح المحادثة والإعدادات', onclick: function () { call('openApp'); } })])
    ]);
  }

  var scrim = h('div', { class: 'scrim', onclick: function (e) { if (e.target === scrim) cancel(); } }, box);
  app.appendChild(scrim);
  if (input) setTimeout(function () { input.focus(); call('keyboard'); }, 150);

  window.onVoice = function (text) {
    if (!text || !input) return;
    input.value = (input.value ? input.value.replace(/\s+$/, '') + ' ' : '') + text;
    grow();
  };
  window.__back = function () { cancel(); return true; };
})();
