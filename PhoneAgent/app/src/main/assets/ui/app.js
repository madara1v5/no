/* Main screen: chat log, first-run setup, settings. Talks to the app through window.Native. */
(function () {
  'use strict';
  var h = UI.h, icon = UI.icon, call = UI.call;
  var app = document.getElementById('app');
  var st = null, last = 0, boot = null, dark = null;
  var view = "", onbStep = 0;
  var sheet = null, sheetClose = null, keySheet = null;
  var tasks = {}, taskOrder = [];
  var els = {};
  var settingsSig = '', testOut = null;
  var bgSeen = null, bg = null;

  // ------------------------------------------------------------------ small things
  function toast(msg) {
    var old = document.querySelector('.toast');
    if (old) old.parentNode.removeChild(old);
    var t = h('div', { class: 'toast', text: msg });
    document.body.appendChild(t);
    setTimeout(function () { if (t.parentNode) t.parentNode.removeChild(t); }, 2600);
  }

  function set(key, value) {
    if (!st) return;
    st.settings[key] = value;
    call('set', key, JSON.stringify(value));
  }

  function closeSheet() {
    if (!sheet) return;
    var fn = sheetClose;
    if (sheet.parentNode) sheet.parentNode.removeChild(sheet);
    sheet = null; sheetClose = null; keySheet = null;
    if (fn) fn();
  }

  /* Bottom sheet. body: node(s). actions: [{label, kind, run}] */
  function openSheet(title, sub, body, actions, onClose) {
    closeSheet();
    var acts = h('div', { class: 'acts' });
    (actions || []).forEach(function (a) {
      var b = h('button', { class: 'btn ' + (a.kind || ''), text: a.label, onclick: function () { a.run(b); } });
      acts.appendChild(b);
    });
    var box = h('div', { class: 'sheet', role: 'dialog', 'aria-label': title }, [
      h('h3', { text: title }),
      sub ? h('p', { class: 'sub', text: sub }) : null,
      body ? h('div', { class: 'body' }, body) : null,
      actions && actions.length ? acts : null
    ]);
    sheet = h('div', { class: 'scrim', onclick: function (e) { if (e.target === sheet) closeSheet(); } }, box);
    sheetClose = onClose || null;
    document.body.appendChild(sheet);
    return box;
  }

  function confirmSheet(title, sub, yesLabel, danger, run) {
    openSheet(title, sub, null, [
      { label: yesLabel, kind: danger ? 'danger' : '', run: function () { closeSheet(); run(); } },
      { label: 'إلغاء', kind: 'quiet', run: closeSheet }
    ]);
  }

  // ------------------------------------------------------------------ chat
  function buildChat() {
    els.state = h('span', { class: 'state' }, [h('i'), els.stateText = h('span', { text: 'جاهز' })]);
    var bar = h('div', { class: 'bar' }, [
      h('h1', { text: 'مساعد الهاتف' }), els.state,
      h('button', { class: 'iconbtn', 'aria-label': 'محادثة جديدة', onclick: askNewChat }, icon('plus')),
      h('button', { class: 'iconbtn', 'aria-label': 'الإعدادات', onclick: function () { show('settings'); } }, icon('tune'))
    ]);
    els.noticeText = h('span');
    els.noticeBtn = h('button', { class: 'btn' });
    els.notice = h('div', { class: 'notice', hidden: true }, [els.noticeText, els.noticeBtn]);
    els.crash = h('div', { class: 'notice crash', hidden: true }, [
      h('span', { text: 'توقّف التطبيق في المرة السابقة بسبب خطأ.' }),
      h('button', { class: 'btn quiet', text: 'نسخ التفاصيل', onclick: function () { call('copy', st ? st.crash : ''); toast('نُسخت التفاصيل'); } }),
      h('button', { class: 'iconbtn', 'aria-label': 'إخفاء', onclick: function () { call('clearCrash'); els.crash.hidden = true; } }, icon('close'))
    ]);
    var ideas = h('div', { class: 'ideas' });
    ['كم نسبة البطارية الآن؟', 'افتح الإعدادات وفعّل الوضع الداكن', 'افتح يوتيوب وابحث عن طريقة تحضير القهوة', 'شغّل الكشّاف'].forEach(function (s) {
      ideas.appendChild(h('button', { onclick: function () { els.input.value = s; grow(); els.input.focus(); } }, [h('span', { text: s }), icon('into')]));
    });
    els.hello = h('div', { class: 'hello' }, [
      h('h2', { text: 'ماذا تريد أن أفعل على هاتفك؟' }),
      h('p', { text: 'اكتب طلبك وسأنفّذه خطوة خطوة أمامك. يمكنك إيقافي في أي لحظة.' }),
      ideas
    ]);
    els.log = h('div', { id: 'log' }, els.hello);
    els.input = h('textarea', { rows: '1', placeholder: 'اكتب ما تريد فعله…', oninput: grow });
    els.send = h('button', { class: 'send', 'aria-label': 'إرسال', onclick: send }, icon('send'));
    els.composer = h('div', { class: 'composer' }, [
      call('hasVoice') ? h('button', { class: 'iconbtn', 'aria-label': 'إدخال صوتي', onclick: function () { call('voice'); } }, icon('mic')) : null,
      els.input, els.send
    ]);
    els.confirmBar = h('div', { class: 'running', hidden: true }, [
      h('button', { class: 'btn', text: 'نعم، نفّذ', onclick: function () { if (!call('confirmAnswer', true)) toast('انتهى السؤال'); poll(); } }),
      h('button', { class: 'btn quiet', text: 'لا', onclick: function () { if (!call('confirmAnswer', false)) toast('انتهى السؤال'); poll(); } })
    ]);
    els.activity = h('span');
    els.runTitle = h('b', { text: 'المساعد يعمل الآن' });
    els.running = h('div', { class: 'running', hidden: true }, [
      h('div', { class: 'what' }, [els.runTitle, els.activity]),
      h('button', { class: 'btn danger', onclick: function () { call('stop'); poll(); } }, [icon('stop'), 'إيقاف'])
    ]);
    return h('div', { class: 'screen', id: 'chat' }, [bar, els.notice, els.crash, els.log, h('div', { class: 'dock' }, [els.running, els.confirmBar, els.composer])]);
  }

  function grow() {
    var t = els.input;
    t.style.height = 'auto';
    if (t.scrollHeight > 0) t.style.height = Math.min(t.scrollHeight, 150) + 'px';
    els.send.disabled = !t.value.trim();
  }

  function send() {
    var text = els.input.value.trim();
    if (!text || !st) return;
    if (st.status === 'asking' && st.question && st.question.kind === 'ask') {
      // a reply to the assistant's question, not a new command
      if (call('answer', text)) { els.input.value = ''; grow(); poll(); }
      else toast('انتهى السؤال');
      return;
    }
    if (!st.hasKey) { openKeySheet(); return; }
    if (!st.service) { toast('فعّل خدمة إمكانية الوصول أولاً'); return; }
    var err = call('send', text);
    if (err) { toast(err); return; }
    els.input.value = '';
    grow();
    poll();
  }

  function askNewChat() {
    if (!st || st.status !== 'idle') { toast('انتظر انتهاء المهمة الحالية أو أوقفها'); return; }
    if (!taskOrder.length) return;
    confirmSheet('بدء محادثة جديدة؟', 'يُمسح سجل هذه المحادثة وينسى المساعد الأوامر السابقة.', 'ابدأ من جديد', false, function () {
      call('newChat');
      poll();
    });
  }

  function resetLog() {
    taskOrder.forEach(function (id) { var t = tasks[id]; if (t.el.parentNode) t.el.parentNode.removeChild(t.el); });
    tasks = {}; taskOrder = [];
    els.hello.hidden = false;
  }

  function taskFor(id, text) {
    var t = tasks[id];
    if (t) return t;
    taskOrder.forEach(function (old) { dropSoft(tasks[old]); });
    t = { id: id, stops: [], finished: false, folded: false };
    t.route = h('div', { class: 'route' });
    t.el = h('div', { class: 'task' }, [text !== null ? h('div', { class: 'cmd', dir: 'auto', text: text }) : null, t.route]);
    tasks[id] = t; taskOrder.push(id);
    els.hello.hidden = true;
    els.log.appendChild(t.el);
    return t;
  }

  function fold(t) {
    if (t.stops.length < 4 || t.foldBtn) return;
    t.folded = true;
    t.foldBtn = h('button', { class: 'fold', onclick: function () {
      t.folded = !t.folded;
      t.stops.forEach(function (n) { n.hidden = t.folded; });
      t.foldBtn.textContent = t.folded ? 'عرض الخطوات (' + t.stops.length + ')' : 'إخفاء الخطوات';
    } }, 'عرض الخطوات (' + t.stops.length + ')');
    t.stops.forEach(function (n) { n.hidden = true; });
    t.route.insertBefore(t.foldBtn, t.route.firstChild);
  }

  function copyReport() {
    call('copy', call('diagnostics') || '');
    toast('نُسخ التقرير. الصقه في رسالتك عند طلب المساعدة');
  }

  function dropSoft(t) {
    if (t && t.soft && t.soft.parentNode) t.soft.parentNode.removeChild(t.soft);
    if (t) t.soft = null;
  }

  function finish(t, cls, text) {
    t.finished = true;
    t.stops.forEach(function (n) { n.classList.remove('live'); });
    t.route.appendChild(h('div', { class: 'result ' + cls, dir: 'auto', text: text }));
    if (cls === 'error') {
      t.route.appendChild(h('button', { class: 'report', text: 'نسخ تقرير الخطأ', onclick: copyReport }));
    } else if (cls === '' && !t.soft) {
      // the newest result only: a way to say "that is not what happened" with the details attached
      t.soft = h('button', { class: 'report soft', text: 'لم يُنفَّذ كما طلبت؟ انسخ التقرير', onclick: copyReport });
      t.route.appendChild(t.soft);
    }
    fold(t);
  }

  function addEvent(e) {
    var t = taskFor(e.task, e.kind === 'user' ? e.text : null);
    if (e.kind === 'user') return;
    if (e.kind === 'step' || e.kind === 'note' || e.kind === 'ask' || e.kind === 'answer') {
      var text = e.kind === 'ask' ? 'سؤال: ' + e.text : e.kind === 'answer' ? 'ردّك: ' + e.text : e.text;
      var n = h('div', { class: 'stop ' + e.kind, dir: 'auto', text: text });
      t.route.appendChild(n);
      t.stops.push(n);
    } else if (e.kind === 'done') {
      finish(t, '', e.text);
    } else if (e.kind === 'error') {
      finish(t, 'error', e.text);
    } else if (e.kind === 'info') {
      if (e.text.indexOf('تم الإيقاف') === 0) finish(t, 'stopped', e.text);
      else t.el.appendChild(h('div', { class: 'meta', text: e.text }));
    }
  }

  function updateChat(s, added) {
    var working = s.status !== 'idle';
    var q = s.status === 'asking' && s.question ? s.question : null;
    els.state.className = 'state' + (!s.service ? ' off' : working ? ' busy' : '');
    els.stateText.textContent = !s.service ? (s.serviceEnabled ? 'الخدمة لا تعمل' : 'الخدمة متوقفة') : s.status === 'asking' ? 'بانتظار ردّك' : working ? 'يعمل، الخطوة ' + (s.step || 1) : 'جاهز';
    els.composer.hidden = working && !(q && q.kind === 'ask');
    els.confirmBar.hidden = !(q && q.kind === 'confirm');
    els.running.hidden = !working;
    els.input.placeholder = q && q.kind === 'ask' ? 'اكتب ردّك على سؤال المساعد…' : 'اكتب ما تريد فعله…';
    els.runTitle.textContent = q ? (q.kind === 'confirm' ? 'موافقتك مطلوبة' : 'المساعد يسألك') : 'المساعد يعمل الآن';
    els.activity.textContent = s.status === 'asking' ? (q && q.text ? q.text : 'ينتظر ردّك على سؤاله') : (s.activity || 'يفكّر في الخطوة التالية…');
    // the whole question (with its line breaks), not one cut-off line; read before the reply box / yes-no buttons below it
    els.activity.style.whiteSpace = q ? 'pre-wrap' : '';
    els.activity.style.wordBreak = q ? 'break-word' : '';
    els.activity.style.maxHeight = q ? '30vh' : '';
    els.activity.style.overflowY = q ? 'auto' : '';
    els.activity.dir = q ? 'auto' : '';
    els.running.style.marginBottom = q ? '.5rem' : '';
    if (!s.service) {
      els.notice.hidden = false;
      els.noticeText.textContent = s.serviceEnabled
        ? 'الخدمة مفعّلة لكنها لا تعمل. افتح إعدادات إمكانية الوصول، أطفئ «مساعد الهاتف» ثم شغّله من جديد.'
        : 'خدمة إمكانية الوصول متوقفة، فلا يستطيع المساعد التحكم بالهاتف.';
      els.noticeBtn.textContent = s.serviceEnabled ? 'فتح الإعدادات' : 'تفعيل';
      els.noticeBtn.onclick = function () { call('openAccessibility'); };
    } else if (!s.hasKey) {
      els.notice.hidden = false;
      els.noticeText.textContent = 'لم يُضف مفتاح Claude API بعد.';
      els.noticeBtn.textContent = 'إضافة المفتاح';
      els.noticeBtn.onclick = openKeySheet;
    } else if (s.device.stalled || !s.device.bgOk) {
      els.notice.hidden = false;
      els.noticeText.textContent = s.device.stalled
        ? 'أوقف هاتفك المساعد وهو في الخلفية. أكمل إعداد «العمل في الخلفية» حتى لا يتوقف في منتصف المهام.'
        : 'قد يوقف هاتفك المساعد حين ينتقل إلى تطبيق آخر. أكمل إعداد «العمل في الخلفية» ثم اختبره.';
      els.noticeBtn.textContent = 'إعداد';
      els.noticeBtn.onclick = openBackground;
    } else {
      els.notice.hidden = true;
    }
    els.crash.hidden = !s.crash;
    // the newest unfinished task shows its latest step as live while working
    var lastId = taskOrder[taskOrder.length - 1], t = tasks[lastId];
    if (t) {
      t.stops.forEach(function (n) { n.classList.remove('live'); });
      if (working && !t.finished && t.stops.length) t.stops[t.stops.length - 1].classList.add('live');
    }
    if (added) els.log.scrollTop = els.log.scrollHeight;
  }

  // ------------------------------------------------------------------ key sheet
  /* A key field the keyboard does not learn from, with a button that shows or hides what was pasted. */
  function keyField(extra, shown, onToggle) {
    var input = h('input', { class: 'field ltr', type: shown ? 'text' : 'password', autocomplete: 'off', autocapitalize: 'off', spellcheck: 'false', placeholder: 'sk-ant-…', style: extra || null });
    var toggle = h('button', { class: 'link', text: shown ? 'إخفاء المفتاح' : 'إظهار المفتاح', onclick: function () {
      var show = input.type === 'password';
      input.type = show ? 'text' : 'password';
      toggle.textContent = show ? 'إخفاء المفتاح' : 'إظهار المفتاح';
      if (onToggle) onToggle(show);
    } });
    return { input: input, toggle: toggle };
  }

  function keyPageLink() {
    return h('button', { class: 'link', text: 'احصل على مفتاح من موقع Anthropic', onclick: function () { call('openKeyPage'); } });
  }

  function openKeySheet() {
    var kf = keyField(), input = kf.input;
    var err = h('div', { class: 'err' });
    var box = openSheet('مفتاح Claude API', 'يبدأ بـ sk-ant- ويُحفظ على هاتفك فقط. كل أمر يُخصم من رصيد هذا المفتاح.', [input, kf.toggle, err, h('div', null, keyPageLink())], [
      { label: 'تحقّق واحفظ', run: function (b) {
        var k = input.value.trim();
        if (!k) { err.textContent = 'الصق المفتاح أولاً.'; return; }
        err.textContent = '';
        b.disabled = true; b.textContent = 'جارٍ التحقق…';
        keySheet.pending = true;
        call('saveKey', k);
        poll();
      } },
      { label: 'إلغاء', kind: 'quiet', run: closeSheet }
    ]);
    keySheet = { err: err, btn: box.querySelector('.acts .btn'), pending: false };
  }

  function updateKeySheet(s) {
    if (!keySheet || !keySheet.pending || !s.keyTest) return;
    if (s.keyTest.state === 'ok') {
      closeSheet();
      toast('حُفظ المفتاح');
      renderSettings(true);
    } else if (s.keyTest.state === 'error') {
      keySheet.pending = false;
      keySheet.err.textContent = s.keyTest.message || 'تعذّر التحقق من المفتاح.';
      keySheet.btn.disabled = false;
      keySheet.btn.textContent = 'تحقّق واحفظ';
    }
  }

  // ------------------------------------------------------------------ settings
  var MODELS = [
    ['claude-sonnet-5-5', 'Sonnet 5.5', 'متوازن بين السرعة والذكاء. الخيار المناسب لأغلب المهام'],
    ['claude-haiku-5-5', 'Haiku 5.5', 'الأسرع والأقل تكلفة، ويناسب المهام البسيطة'],
    ['claude-opus-5-5', 'Opus 5.5', 'أقوى في المهام الصعبة، وأعلى تكلفة'],
    ['claude-fable-5-2', 'Fable 5.2', 'الأقوى للمهام الطويلة والمعقّدة، والأعلى تكلفة'],
    ['custom', 'نموذج آخر', 'تكتب معرّف النموذج بنفسك']
  ];
  var CONFIRM = [
    ['sensitive', 'قبل الدفع والحذف', 'يسألك قبل الضغط على أزرار الشراء والتحويل والحذف. الخيار المستحسن'],
    ['every', 'قبل كل خطوة', 'تراجع كل فعل قبل تنفيذه. أبطأ، وأنسب للتجربة الأولى'],
    ['money', 'قبل الدفع والتحويل فقط', 'لا يسألك قبل الحذف']
  ];
  var ACCENTS = { cobalt: ['#2447D6', '#8FA8FF'], teal: ['#0B7480', '#63D2DA'], plum: ['#7438BE', '#C6A1FF'], rose: ['#B8245A', '#FF93B6'] };

  function sections(s) {
    var cfg = s.settings, blocked = (cfg.blockedApps || []).length;
    return [
      { id: 'account', title: 'الحساب والنموذج', rows: [
        { type: 'nav', label: 'مفتاح Claude API', value: s.hasKey ? s.keyHint : 'غير مضاف', ltr: s.hasKey, run: openKeySheet },
        { type: 'select', key: 'model', label: 'النموذج', options: MODELS },
        cfg.model === 'custom' ? { type: 'text', key: 'customModel', label: 'معرّف النموذج', placeholder: 'claude-…', ltr: true } : null,
        { type: 'seg', key: 'effort', label: 'مستوى التفكير', hint: 'كم يفكّر النموذج قبل كل خطوة. «سريع» يردّ في ثوانٍ ويكفي للمهام البسيطة، و«عميق» أدقّ في المهام الطويلة لكنه أبطأ وأعلى تكلفة', options: [['low', 'سريع'], ['medium', 'متوازن'], ['high', 'عميق']] },
        { type: 'slider', key: 'maxTokens', label: 'أقصى طول لردّ النموذج', hint: 'يشمل تفكير النموذج قبل كل خطوة. إن انقطع الرد يرفعه المساعد تلقائياً لتلك الخطوة', min: 1024, max: 16000, step: 512, unit: 'توكن' },
        { type: 'text', key: 'baseUrl', label: 'عنوان خادم API', hint: 'غيّره فقط إن كنت تستخدم خادماً وسيطاً', placeholder: 'https://api.anthropic.com', ltr: true }
      ] },
      { id: 'run', title: 'التنفيذ', rows: [
        { type: 'slider', key: 'maxSteps', label: 'أقصى عدد خطوات للمهمة', hint: 'يتوقف المساعد عند بلوغه، فلا يستهلك رصيدك إن علق', min: 5, max: 150, step: 5, unit: 'خطوة' },
        { type: 'slider', key: 'settleMs', label: 'الانتظار بعد كل فعل', hint: 'زِده إن كان هاتفك أو اتصالك بطيئاً', min: 200, max: 3000, step: 100, unit: 'مللي ثانية' },
        { type: 'toggle', key: 'waitIdle', label: 'انتظار استقرار الشاشة', hint: 'ينتظر حتى تتوقف الشاشة عن التغيّر قبل قراءتها' },
        { type: 'seg', key: 'tapMode', label: 'طريقة الضغط', hint: 'اللمسة تحاكي إصبعك وتعمل في كل التطبيقات. النقر المباشر أسرع لكنه يفشل في بعضها', options: [['gesture', 'لمسة على الشاشة'], ['click', 'نقر مباشر']] }
      ] },
      { id: 'vision', title: 'رؤية الشاشة', rows: [
        { type: 'seg', key: 'shotMode', label: 'لقطات الشاشة', hint: s.device.canScreenshot ? 'يقرأ المساعد عناصر الشاشة كنص، ويلتقط صورة حين لا يكفي النص. الصور تزيد التكلفة' : 'لقطات الشاشة تحتاج أندرويد 11 أو أحدث. المساعد يعمل على هاتفك من نص العناصر فقط', options: [['auto', 'عند الحاجة'], ['always', 'مع كل خطوة'], ['never', 'أبداً']] },
        { type: 'seg', key: 'imageSide', label: 'دقة اللقطة', hint: 'دقة أعلى تعني فهماً أدق وتكلفة أكبر', options: [[768, 'منخفضة'], [1024, 'متوسطة'], [1344, 'عالية'], [1568, 'الأعلى']] },
        { type: 'slider', key: 'jpegQuality', label: 'جودة ضغط اللقطة', min: 40, max: 95, step: 5, unit: '%' },
        { type: 'toggle', key: 'includeKeyboard', label: 'قراءة أزرار لوحة المفاتيح', hint: 'فعّله إن احتاج المساعد للضغط على مفاتيح بعينها' },
        { type: 'toggle', key: 'includeAllViews', label: 'قراءة العناصر الثانوية', hint: 'فعّله إن لم يجد المساعد أزراراً ظاهرة في تطبيق ما' }
      ] },
      { id: 'safety', title: 'الأمان', rows: [
        { type: 'select', key: 'confirmMode', label: 'متى يطلب موافقتك', options: CONFIRM },
        { type: 'nav', label: 'تطبيقات محظورة على المساعد', hint: 'لن يفتحها ولن يضغط داخلها، مثل تطبيق البنك', value: blocked ? String(blocked) : 'لا يوجد', run: openAppsSheet }
      ] },
      { id: 'talk', title: 'المحادثة', rows: [
        { type: 'toggle', key: 'remember', label: 'تذكّر الأوامر السابقة', hint: 'يفهم «أكمل» و«كرّرها». إيقافه يقلّل التكلفة' },
        { type: 'seg', key: 'replyLang', label: 'لغة ردّ المساعد', options: [['auto', 'مثل لغتي'], ['ar', 'العربية'], ['en', 'English']] },
        { type: 'area', key: 'instructions', label: 'تعليمات دائمة', hint: 'يتبعها في كل مهمة', placeholder: 'مثال: استخدم كروم دائماً للبحث، ولا ترسل أي رسالة قبل أن تعرضها عليّ.' },
        { type: 'seg', key: 'voiceLang', label: 'لغة الإدخال الصوتي', options: [['auto', 'لغة الهاتف'], ['ar', 'العربية'], ['en', 'English']] }
      ] },
      { id: 'away', title: 'الرد التلقائي عند غيابي', rows: [
        { type: 'autoswitch', label: 'الرد على العملاء عند غيابي', hint: 'يفتح Messenger كل بضع دقائق ويردّ على من راسلك ولم يتلقَّ ردّاً بعد، ويُحيل إليك ما يحتاج قراراً منك. يعمل والهاتف مفتوح وغير مقفل: إن قُفلت الشاشة أثناء الرد ينتهي التشغيل برسالة توضّح ذلك' },
        { type: 'autostatus' },
        { type: 'area', key: 'businessInfo', label: 'معلومات نشاطك', hint: 'ما يحتاجه الزبون: ساعات العمل، الأسعار، العنوان، طرق الدفع والتوصيل، وسياسة الاسترجاع. المساعد لا يعرف إلا ما تكتبه هنا، وما ليس فيه يحيله إليك', placeholder: 'مثال: مفتوحون من السبت إلى الخميس من 9 ص إلى 6 م. العنوان: … التوصيل داخل المدينة خلال يومين. الأسعار تبدأ من …' },
        { type: 'number', key: 'intervalMinutes', label: 'كل كم دقيقة يفتح Messenger', hint: 'بين دقيقتين وستين دقيقة', min: 2, max: 60, unit: 'دقيقة' },
        { type: 'number', key: 'maxRepliesPerHour', label: 'أقصى عدد ردود في الساعة', hint: 'حدّ أمان: لا يتجاوزه المساعد في الساعة الواحدة. بين 1 و60', min: 1, max: 60, unit: 'رد' },
        { type: 'number', key: 'dailyTokenBudget', label: 'ميزانية التوكنات اليومية', hint: 'أقصى ما يستهلكه الرد التلقائي في اليوم، ثم يتوقف حتى الغد. بين 20000 و5000000', min: 20000, max: 5000000, unit: 'توكن' },
        { type: 'toggle', key: 'disclose', label: 'أعرّف نفسي كمساعد آلي', hint: 'في أول ردّ لكل عميل يذكر المساعد أنه آلي، وأن صاحب النشاط يتابع بنفسه عند الحاجة' },
        { type: 'autolog', label: 'سجل الرد التلقائي', hint: 'آخر 30 حدثاً: الردود المرسلة، والمحادثات التي تحتاج ردّك، وتشغيلات المساعد' }
      ] },
      { id: 'look', title: 'الواجهة', rows: [
        { type: 'seg', key: 'theme', label: 'المظهر', options: [['system', 'مثل الهاتف'], ['light', 'فاتح'], ['dark', 'داكن']] },
        { type: 'swatch', key: 'accent', label: 'اللون' },
        { type: 'seg', key: 'fontScale', label: 'حجم الخط', options: [['s', 'صغير'], ['m', 'متوسط'], ['l', 'كبير']] },
        { type: 'toggle', key: 'bubble', label: 'الزر العائم', hint: 'زر صغير فوق كل التطبيقات، ترسل منه أمراً يخصّ الشاشة التي أمامك' },
        { type: 'seg', key: 'pillPos', label: 'موضع شريط التنفيذ', hint: 'الشريط الذي يظهر فوق التطبيقات أثناء العمل وفيه زر الإيقاف', options: [['top', 'أعلى الشاشة'], ['bottom', 'أسفل الشاشة']] },
        { type: 'seg', key: 'afterFinish', label: 'بعد انتهاء المهمة', options: [['auto', 'حسب المهمة'], ['chat', 'العودة للمحادثة'], ['stay', 'البقاء في مكاني']] },
        { type: 'slider', key: 'resultSeconds', label: 'مدة بقاء بطاقة النتيجة', min: 3, max: 30, step: 1, unit: 'ثانية' },
        { type: 'toggle', key: 'keepScreenOn', label: 'إبقاء الشاشة مضاءة أثناء التنفيذ' },
        { type: 'toggle', key: 'vibrate', label: 'اهتزاز عند الانتهاء' },
        { type: 'toggle', key: 'notify', label: 'إشعار عند الانتهاء', after: function (v) { if (v && !s.device.notifications) call('requestNotifications'); } }
      ] },
      { id: 'perm', title: 'الصلاحيات', rows: [
        { type: 'status', label: 'خدمة إمكانية الوصول', hint: 'لازمة لرؤية الشاشة والضغط عليها', ok: s.service, okText: 'تعمل', badText: s.serviceEnabled ? 'مفعّلة لكنها لا تعمل' : 'متوقفة', fix: s.serviceEnabled ? 'أعد تشغيلها' : 'تفعيل', run: function () { call('openAccessibility'); } },
        { type: 'status', label: 'الإشعارات', ok: s.device.notifications, okText: 'مسموحة', badText: 'غير مسموحة', fix: 'السماح', run: function () { call('requestNotifications'); } },
        { type: 'nav', label: 'العمل في الخلفية', hint: 'خطوات تمنع الهاتف من إيقاف المساعد حين ينتقل إلى تطبيق آخر، ومعها اختبار يبيّن النتيجة', value: s.device.stalled ? 'يتوقف' : s.device.bgOk ? 'يعمل' : 'لم يُختبر', run: openBackground },
        { type: 'status', label: 'العمل دون قيود البطارية', hint: 'يمنع النظام من إيقاف المساعد في منتصف مهمة طويلة', ok: s.device.battery, okText: 'مسموح', badText: 'مقيّد', fix: 'السماح', run: function () { call('openBattery'); } },
        { type: 'seg', key: 'keepAlive', label: 'إشعار البقاء نشطاً', hint: s.device.alive ? 'إشعار ثابت يُبقي المساعد حياً في الخلفية. من دونه قد يوقفه الهاتف بعد أن يفتح تطبيقاً آخر' : 'إشعار ثابت يُبقي المساعد حياً في الخلفية. لا يعمل الآن: افتح التطبيق مرة بعد تفعيله', options: [['always', 'دائماً'], ['tasks', 'أثناء المهام'], ['off', 'إيقاف']] },
        { type: 'nav', label: 'فتح التطبيقات مباشرة', hint: s.device.bgBlocked
            ? 'هاتفك منع المساعد من فتح تطبيق أو نافذة وهو في الخلفية، فصار يفتحها من الشاشة الرئيسية وهذا أبطأ. فعّل إذن «عرض النوافذ المنبثقة أثناء التشغيل في الخلفية» من أذونات التطبيق'
            : 'هواتف Xiaomi و Redmi و POCO و Vivo و Oppo تحتاج إذن «عرض النوافذ المنبثقة أثناء التشغيل في الخلفية»، ومن دونه يفتح المساعد التطبيقات من الشاشة الرئيسية',
          value: s.device.bgBlocked ? 'ممنوع' : 'لم يُرصد منع', run: function () { call('openBackgroundStart'); } },
        { type: 'nav', label: 'صفحة التطبيق في إعدادات النظام', run: function () { call('openAppInfo'); } }
      ] },
      { id: 'data', title: 'البيانات', rows: [
        { type: 'nav', label: 'فحص المساعد', hint: 'يتحقق من قراءة الشاشة واللمس ولقطة الشاشة، ويرسل طلباً حقيقياً إلى Claude', run: openSelfTest },
        { type: 'nav', label: 'نسخ سجل التشخيص', hint: 'فيه تفاصيل آخر الطلبات والأخطاء. تُحذف منه أوامرك وردودك وما يكتبه المساعد ومفتاح API، وقد تبقى فيه أسماء التطبيقات والأزرار. أرفقه عند طلب المساعدة', run: function () { call('copy', call('diagnostics') || ''); toast('نُسخ السجل'); } },
        { type: 'nav', label: 'إعادة كل الإعدادات إلى الأصل', hint: 'يبقى مفتاح API محفوظاً', danger: true, run: function () {
          confirmSheet('إعادة كل الإعدادات إلى الأصل؟', 'ترجع كل الخيارات إلى قيمها الأولى. مفتاح API لا يُحذف.', 'أعد الإعدادات', true, function () { call('resetSettings'); poll(); renderSettings(true); });
        } }
      ] }
    ];
  }

  function rowText(r) {
    return h('div', { class: 'txt' }, [h('b', { text: r.label }), r.hint ? h('small', { text: r.hint }) : null]);
  }

  function optionLabel(options, value) {
    for (var i = 0; i < options.length; i++) if (options[i][0] === value) return options[i][1];
    return String(value);
  }

  function buildRow(r, s) {
    var cfg = s.settings, v = r.key ? cfg[r.key] : undefined;
    if (r.type === 'toggle') {
      var box = h('input', { type: 'checkbox', checked: !!v, 'aria-label': r.label, onchange: function () { set(r.key, box.checked); if (r.after) r.after(box.checked); applyLook(); } });
      return h('label', { class: 'row' }, [rowText(r), h('span', { class: 'switch' }, [box, h('span')])]);
    }
    if (r.type === 'seg') {
      var seg = h('div', { class: 'seg', role: 'group', 'aria-label': r.label });
      r.options.forEach(function (o) {
        seg.appendChild(h('button', { class: o[0] === v ? 'on' : '', text: o[1], onclick: function () { set(r.key, o[0]); applyLook(); renderSettings(true); } }));
      });
      return h('div', { class: 'row stack' }, [rowText(r), seg]);
    }
    if (r.type === 'slider') {
      var fmt = function (n) { return r.unit === '%' ? n + '%' : n + ' ' + r.unit; };
      var fill = function () { range.style.setProperty('--pct', ((range.value - r.min) / (r.max - r.min) * 100) + '%'); };
      var out = h('output', { text: fmt(v) });
      var range = h('input', { type: 'range', min: r.min, max: r.max, step: r.step, value: v, 'aria-label': r.label,
        oninput: function () { out.textContent = fmt(range.value); fill(); },
        onchange: function () { set(r.key, Number(range.value)); } });
      fill();
      return h('div', { class: 'row stack' }, [rowText(r), h('div', { class: 'slide' }, [range, out])]);
    }
    if (r.type === 'swatch') {
      var sw = h('div', { class: 'swatches' });
      Object.keys(ACCENTS).forEach(function (name) {
        sw.appendChild(h('button', { class: name === v ? 'on' : '', 'aria-label': name, style: 'background:' + ACCENTS[name][dark ? 1 : 0],
          onclick: function () { set(r.key, name); applyLook(); renderSettings(true); } }));
      });
      return h('div', { class: 'row' }, [rowText(r), sw]);
    }
    if (r.type === 'select') {
      return h('button', { class: 'row', onclick: function () { openSelect(r); } }, [rowText(r), h('span', { class: 'val', text: optionLabel(r.options, v) }), h('span', { class: 'chev' }, icon('into'))]);
    }
    if (r.type === 'text' || r.type === 'area') {
      var shown = v ? String(v) : (r.type === 'area' ? 'لا يوجد' : '');
      return h('button', { class: 'row', onclick: function () { openText(r); } }, [rowText(r), h('span', { class: 'val' + (r.ltr ? ' ltr' : ''), text: shown }), h('span', { class: 'chev' }, icon('into'))]);
    }
    if (r.type === 'status') {
      return h('div', { class: 'row' }, [rowText(r),
        r.ok ? h('span', { class: 'okmark', text: r.okText }) : h('span', { class: 'badmark', text: r.badText }),
        r.ok ? null : h('button', { class: 'btn mini', text: r.fix, onclick: r.run })]);
    }
    if (r.type === 'number') {
      var numShown = (v === undefined || v === null ? '' : String(v)) + ' ' + r.unit;
      return h('button', { class: 'row', onclick: function () { openText(r); } }, [rowText(r), h('span', { class: 'val ltr', text: numShown }), h('span', { class: 'chev' }, icon('into'))]);
    }
    if (r.type === 'autoswitch') return autoSwitchRow(r);
    if (r.type === 'autostatus') return autoStatusRow(r);
    if (r.type === 'autolog') return autoLogRow(r);
    // nav
    return h('button', { class: 'row' + (r.danger ? ' danger' : ''), onclick: r.run }, [rowText(r),
      r.value ? h('span', { class: 'val' + (r.ltr ? ' ltr' : ''), text: r.value }) : null, h('span', { class: 'chev' }, icon('into'))]);
  }

  function buildSettings() {
    els.page = h('div', { class: 'page' });
    return h('div', { class: 'screen', id: 'settings', hidden: true }, [
      h('div', { class: 'bar' }, [
        h('button', { class: 'iconbtn', 'aria-label': 'رجوع', onclick: function () { show('chat'); } }, icon('back')),
        h('h1', { text: 'الإعدادات' })
      ]),
      els.page
    ]);
  }

  function sig(s) {
    return [s.service, s.serviceEnabled, s.hasKey, s.keyHint, s.device.notifications, s.device.battery, s.device.canScreenshot, s.device.bgBlocked,
      s.device.stalled, s.device.bgOk, s.device.alive].join('|');
  }

  function renderSettings(force) {
    if (!st || !els.page) return;
    var now = sig(st);
    if (!force && now === settingsSig) return;
    settingsSig = now;
    var top = els.page.scrollTop;
    UI.clear(els.page);
    autoEls = {};   // the away auto-reply rows register their live nodes here while they are drawn
    var secs = sections(st), jump = h('div', { class: 'jump' });
    els.page.appendChild(jump);
    secs.forEach(function (sec) {
      var group = h('div', { class: 'group' });
      sec.rows.forEach(function (r) { if (r) group.appendChild(buildRow(r, st)); });
      var node = h('div', { class: 'sec' }, [h('h2', { text: sec.title }), group]);
      els.page.appendChild(node);
      jump.appendChild(h('button', { text: sec.title, onclick: function () { els.page.scrollTop = node.offsetTop - 8; } }));
    });
    els.page.appendChild(h('p', { class: 'about' }, [
      'مساعد الهاتف، الإصدار ' + st.version + '. ',
      'يعمل على ' + st.device.model + ' بنظام أندرويد ' + st.device.android + '. ',
      'الخط المستخدم IBM Plex Sans Arabic برخصة SIL Open Font License.'
    ]));
    refreshAuto();
    els.page.scrollTop = top;
  }

  function openSelfTest() {
    var out = h('p', { class: 'ask-text', style: 'font-weight:400;font-size:.95rem', text: 'جارٍ الفحص… قد يستغرق نصف دقيقة.' });
    openSheet('فحص المساعد', null, [out], [
      { label: 'نسخ النتيجة', run: function () { call('copy', out.textContent); toast('نُسخت النتيجة'); } },
      { label: 'إغلاق', kind: 'quiet', run: closeSheet }
    ], function () { testOut = null; });
    testOut = out;
    call('selfTest');
    poll();
  }

  // ------------------------------------------------------------------ working in the background
  /* Where each phone maker keeps the switches that let an app stay running. */
  function makerTip(m) {
    m = m || '';
    function is() { for (var i = 0; i < arguments.length; i++) if (m.indexOf(arguments[i]) >= 0) return true; return false; }
    if (is('xiaomi', 'redmi', 'poco')) return 'في هواتف Xiaomi و Redmi و POCO: فعّل «التشغيل التلقائي»، واجعل «توفير البطارية» على «بلا قيود»، ومن «أذونات أخرى» فعّل «عرض النوافذ المنبثقة أثناء التشغيل في الخلفية».';
    if (is('huawei', 'honor')) return 'في هواتف Honor و Huawei: الإعدادات ← التطبيقات ← تشغيل التطبيقات (أو الإعدادات ← البطارية ← تشغيل التطبيقات في الإصدارات الأقدم)، أوقف «الإدارة تلقائياً» لهذا التطبيق وفعّل الخيارات الثلاثة التي تظهر.';
    if (is('oppo', 'realme', 'oneplus')) return 'في هواتف Oppo و Realme و OnePlus: من صفحة التطبيق ← استخدام البطارية، فعّل «السماح بالنشاط في الخلفية» و«السماح بالتشغيل التلقائي».';
    if (is('vivo', 'iqoo')) return 'في هواتف Vivo: الإعدادات ← البطارية ← استهلاك البطارية في الخلفية، واسمح لهذا التطبيق، ثم فعّل له «التشغيل التلقائي».';
    if (is('samsung')) return 'في هواتف Samsung: من صفحة التطبيق ← البطارية اختر «غير مقيّد»، وتأكد أنه ليس ضمن «تطبيقات في وضع السكون».';
    if (is('tecno', 'infinix', 'itel', 'transsion')) return 'في هواتف Tecno و Infinix و itel: افتح Phone Master ← إدارة التطبيقات ← التشغيل التلقائي وفعّله لهذا التطبيق.';
    return 'يسمّيه بعض الهواتف «التشغيل التلقائي» وبعضها «إدارة تشغيل التطبيقات»، وتجده في إعدادات البطارية أو التطبيقات. إن لم يكن في هاتفك فتجاوز هذه الخطوة.';
  }

  function showBg(s) {
    if (!bg) return;
    var t = s.bgTest || {}, running = t.state === 'running';
    bg.btn.disabled = running || !s.service || s.status !== 'idle';
    bg.btn.textContent = running ? 'يختبر الآن…' : (t.state === 'pass' || t.state === 'fail') ? 'أعد الاختبار' : 'اختبر الآن';
    UI.clear(bg.out);
    if (t.state !== 'pass' && t.state !== 'fail') { bg.out.hidden = true; return; }
    bg.out.hidden = false;
    bg.out.className = 'testout ' + t.state;
    bg.out.appendChild(h('b', { text: t.state === 'pass' ? 'هاتفك يترك المساعد يعمل في الخلفية.' : 'هاتفك يعطّل المساعد في الخلفية. نفّذ الخطوات أعلاه ثم أعد الاختبار.' }));
    String(t.message || '').split('\n').forEach(function (line) {
      line = line.trim();
      if (!line) return;
      var mark = line.charAt(0), ok = mark === '✓', bad = mark === '✗';
      bg.out.appendChild(h('div', { class: 'line' + (ok ? ' ok' : bad ? ' bad' : ' dev'), dir: 'auto' }, [
        ok || bad ? h('i', { text: mark }) : null, h('span', { text: ok || bad ? line.slice(1).trim() : line })
      ]));
    });
    bg.out.appendChild(h('button', { class: 'link', text: 'نسخ النتيجة مع سجل التشخيص', onclick: function () {
      call('copy', (t.message || '') + '\n' + (call('diagnostics') || ''));
      toast('نُسخت النتيجة');
    } }));
  }

  function openBackground() {
    if (!st) return;
    var d = st.device, maker = d.maker || '';
    var honor = maker.indexOf('honor') >= 0 || maker.indexOf('huawei') >= 0;
    var steps = h('ol', { class: 'steps' }, [
      h('li', null, [h('b', { text: 'اسمح له بالعمل دون قيود البطارية' }),
        h('small', { text: d.battery ? 'تمّ: البطارية غير مقيّدة لهذا التطبيق.' : 'اختر «السماح». وإن فُتحت صفحة البطارية فاختر «غير مقيّد» أو «بلا قيود».' }),
        d.battery ? null : h('button', { class: 'btn mini', text: 'السماح', onclick: function () { call('openBattery'); } })]),
      d.notifications ? null : h('li', null, [h('b', { text: 'اسمح له بالإشعارات' }),
        h('small', { text: 'ليظهر إشعار «يبقى نشطاً»، وهو ما يُبقي المساعد حياً وهو في الخلفية.' }),
        h('button', { class: 'btn mini', text: 'السماح بالإشعارات', onclick: function () { call('requestNotifications'); } })]),
      h('li', null, [h('b', { text: 'فعّل له التشغيل التلقائي' }), h('small', { text: makerTip(d.maker) }),
        h('button', { class: 'btn mini quiet', text: 'فتح الصفحة', onclick: function () { call('openAutostart'); } })]),
      d.duraspeed ? h('li', null, [h('b', { text: 'استثنِه من DuraSpeed' }),
        h('small', { text: 'في هاتفك خاصية DuraSpeed، وهي توقف التطبيقات التي ليست في الواجهة. افتحها وفعّل مفتاح «مساعد الهاتف» في قائمتها، أو أوقف DuraSpeed كلها.' }),
        h('button', { class: 'btn mini quiet', text: 'فتح DuraSpeed', onclick: function () { call('openDuraSpeed'); } })]) : null,
      h('li', null, [h('b', { text: 'اقفله في التطبيقات الأخيرة' }),
        h('small', { text: honor
          ? 'افتح التطبيقات الأخيرة واسحب بطاقة «مساعد الهاتف» إلى الأسفل حتى يظهر رمز القفل، فلا يُغلق عند تنظيفها.'
          : 'افتح شاشة التطبيقات الأخيرة، واضغط مطوّلاً على بطاقة «مساعد الهاتف» ثم اختر القفل، فلا يُغلق عند تنظيفها.' })])
    ]);
    var out = h('div', { class: 'testout', hidden: true });
    var note = h('p', { class: 'sub', text: 'الاختبار يُخرج التطبيق إلى الشاشة الرئيسية سبع ثوانٍ ثم يعيده. إن لم يعد وحده فافتحه بنفسك لترى النتيجة.' });
    var box = openSheet('العمل في الخلفية', 'حين يفتح المساعد تطبيقاً آخر يصير هو في الخلفية. بعض الهواتف توقف تطبيقات الخلفية أو تقطع عنها الإنترنت، فيتوقف المساعد بعد فتح التطبيق. هذه الخطوات تمنع ذلك.', [steps, note, out], [
      { label: 'اختبر الآن', run: function () { call('backgroundTest'); poll(); } },
      { label: 'إغلاق', kind: 'quiet', run: closeSheet }
    ], function () { bg = null; });
    bg = { out: out, btn: box.querySelector('.acts .btn'), sig: bgSig(st) };
    showBg(st);
  }

  /* What the steps in the sheet are written from: when it changes, the sheet is drawn again. */
  function bgSig(s) { return [s.device.battery, s.device.notifications, s.device.duraspeed, s.device.maker].join('|'); }

  function openSelect(r) {
    var list = [];
    r.options.forEach(function (o) {
      list.push(h('button', { class: 'pick' + (st.settings[r.key] === o[0] ? ' on' : ''), onclick: function () { set(r.key, o[0]); closeSheet(); renderSettings(true); } }, [
        h('span', { class: 'dot' }, icon('check')),
        h('span', null, [h('b', { text: o[1] }), o[2] ? h('small', { text: o[2] }) : null])
      ]));
    });
    openSheet(r.label, null, list, [{ label: 'إغلاق', kind: 'quiet', run: closeSheet }]);
  }

  function openText(r) {
    var area = r.type === 'area', num = r.type === 'number';
    var input = h(area ? 'textarea' : 'input', { class: 'field' + (r.ltr || num ? ' ltr' : ''), placeholder: r.placeholder || '', autocapitalize: 'off', spellcheck: 'false' });
    if (!area) input.setAttribute('type', num ? 'number' : 'text');
    if (num) { input.setAttribute('inputmode', 'numeric'); input.setAttribute('min', r.min); input.setAttribute('max', r.max); }
    input.value = st.settings[r.key] || '';
    var err = h('div', { class: 'err' });
    openSheet(r.label, r.hint || null, [input, err], [
      { label: 'حفظ', run: function () {
        var v = input.value.trim();
        if (r.key === 'baseUrl' && v && !/^https?:\/\/[^\s\/]+\S*$/.test(v)) { err.textContent = 'اكتب عنواناً يبدأ بـ https://'; return; }
        if (r.key === 'customModel' && (!v || /\s/.test(v))) { err.textContent = 'اكتب معرّف النموذج، مثل claude-sonnet-5-5'; return; }
        if (num) {
          var n = Number(v);
          if (!/^\d+$/.test(v) || n < r.min || n > r.max) { err.textContent = 'اكتب عدداً صحيحاً بين ' + r.min + ' و' + r.max; return; }
          set(r.key, n); closeSheet(); renderSettings(true); return;
        }
        set(r.key, v); closeSheet(); renderSettings(true);
      } },
      { label: 'إلغاء', kind: 'quiet', run: closeSheet }
    ]);
    setTimeout(function () { input.focus(); }, 60);
  }

  function openAppsSheet() {
    var apps = UI.json(call('apps'), []) || [];
    var chosen = {};
    (st.settings.blockedApps || []).forEach(function (p) { chosen[p] = true; });
    var list = h('div');
    var search = h('input', { class: 'field', type: 'text', placeholder: 'ابحث باسم التطبيق', oninput: draw });
    function draw() {
      var q = search.value.trim().toLowerCase();
      UI.clear(list);
      var shown = 0;
      apps.forEach(function (a) {
        if (q && a.label.toLowerCase().indexOf(q) < 0 && a.pkg.toLowerCase().indexOf(q) < 0) return;
        shown++;
        var row = h('button', { class: 'pick box' + (chosen[a.pkg] ? ' on' : ''), onclick: function () {
          chosen[a.pkg] = !chosen[a.pkg];
          row.classList.toggle('on', !!chosen[a.pkg]);
        } }, [h('span', { class: 'dot' }, icon('check')), h('span', null, [h('b', { text: a.label }), h('small', { class: 'ltr', text: a.pkg })])]);
        list.appendChild(row);
      });
      if (!shown) list.appendChild(h('p', { class: 'sub', text: apps.length ? 'لا يوجد تطبيق بهذا الاسم.' : 'تعذّر قراءة قائمة التطبيقات.' }));
    }
    draw();
    openSheet('تطبيقات محظورة على المساعد', 'اختر التطبيقات التي لا تريد أن يفتحها المساعد أو يضغط داخلها.', [search, list], [
      { label: 'حفظ', run: function () {
        set('blockedApps', Object.keys(chosen).filter(function (p) { return chosen[p]; }));
        closeSheet(); renderSettings(true);
      } },
      { label: 'إلغاء', kind: 'quiet', run: closeSheet }
    ]);
  }

  // ------------------------------------------------------------------ away auto-reply
  /* Live nodes of the auto-reply rows, drawn again with each settings screen (see renderSettings). */
  var autoEls = null, autoTimer = null;
  var AUTO_KIND = { sent: 'تم الرد', flagged: 'يحتاج ردّك', run: 'تشغيل' };

  function two(n) { return n < 10 ? '0' + n : String(n); }

  /* "كل دقيقتين" / "كل 5 دقائق" / "كل 15 دقيقة": the Arabic plural depends on the number. */
  function everyMinutes(n) {
    n = Number(n) || 5;
    if (n === 2) return 'دقيقتين';
    return n >= 3 && n <= 10 ? n + ' دقائق' : n + ' دقيقة';
  }

  /* Local time of a log entry; the date is shown too when it is not from today. */
  function fmtTime(ms) {
    var d = new Date(ms), hm = two(d.getHours()) + ':' + two(d.getMinutes());
    if (d.toDateString() === new Date().toDateString()) return hm;
    return two(d.getDate()) + '/' + two(d.getMonth() + 1) + ' ' + hm;
  }

  /* The switch. Turning it on or off goes through the engine, which saves it and starts or stops the scheduler. */
  function autoSwitchRow(r) {
    var box = h('input', { type: 'checkbox', checked: !!(st && st.settings.autoReply), 'aria-label': r.label, onchange: function () {
      var v = box.checked;
      if (st) st.settings.autoReply = v;
      if (v && st && !st.service) toast('الرد التلقائي يحتاج خدمة إمكانية الوصول');
      call('setAutoReply', v);
      setTimeout(refreshAuto, 400);
    } });
    if (autoEls) autoEls.box = box;
    return h('label', { class: 'row' }, [rowText(r), h('span', { class: 'switch' }, [box, h('span')])]);
  }

  /* Status text and the pause / resume buttons. */
  function autoStatusRow() {
    var txt = h('div', { class: 'txt' });
    if (autoEls) autoEls.status = txt;
    var pause = h('button', { class: 'btn mini quiet', text: 'إيقاف مؤقت لساعة', onclick: function () { call('pauseAutoReply', 60); toast('أُوقف الرد التلقائي لمدة ساعة'); refreshAuto(); } });
    var resume = h('button', { class: 'btn mini quiet', text: 'استئناف', onclick: function () { call('pauseAutoReply', 0); toast('استُؤنف الرد التلقائي'); refreshAuto(); } });
    return h('div', { class: 'row stack' }, [txt, h('div', { style: 'display:flex;gap:.5rem' }, [pause, resume])]);
  }

  /* The last log entries, newest first. */
  function autoLogRow(r) {
    var list = h('div', { class: 'autolog' });
    if (autoEls) autoEls.log = list;
    return h('div', { class: 'row stack' }, [rowText(r), list]);
  }

  function logEntry(e) {
    var when = e.t ? fmtTime(Number(e.t)) : '';
    var kind = AUTO_KIND[e.kind] || AUTO_KIND.run;
    var detail = e.kind === 'run' ? String(e.text || '') : String(e.customer || '') + (e.text ? ': ' + e.text : '');
    return h('div', { class: 'row', style: 'min-height:0;padding:.6rem 1rem' }, [h('div', { class: 'txt' }, [
      h('b', { text: kind + (when ? ' · ' + when : '') }),
      h('small', { dir: 'auto', text: detail })
    ])]);
  }

  /* Fills the status and the log from the engine. Called by the timer, after each action, and when the screen is drawn. */
  function refreshAuto() {
    if (!autoEls) return;
    var s = UI.json(call('autoReplyState'), null), cfg = st ? st.settings : {};
    // the engine answers "{}" when it cannot read its state: that is not a state, so do not show it as "off"
    if (s && typeof s.enabled !== 'boolean') s = null;
    if (autoEls.box && s) autoEls.box.checked = s.enabled;
    if (autoEls.status) {
      UI.clear(autoEls.status);
      if (!s) {
        autoEls.status.appendChild(h('b', { text: 'تعذّر قراءة حالة الرد التلقائي.' }));
      } else {
        var head = !s.enabled ? 'متوقف' : s.paused ? 'موقّف مؤقتاً' : 'مفعّل';
        var lines = [];
        if (!s.enabled) lines.push('لن يفتح Messenger حتى تفعّله.');
        else if (s.paused) lines.push('يستأنف وحده' + (s.pausedUntilMs ? ' حتى ' + fmtTime(s.pausedUntilMs) : '') + '.');
        else lines.push('يفتح Messenger كل ' + everyMinutes(cfg.intervalMinutes) + (s.running ? '، ويعمل الآن.' : '.'));
        lines.push(s.lastRunMs ? 'آخر تشغيل ' + fmtTime(s.lastRunMs) + (s.lastSummary ? ': ' + s.lastSummary : '') : 'لم يبدأ أي تشغيل بعد.');
        lines.push('ردود اليوم: ' + (s.repliesToday || 0) + '، وفي آخر ساعة: ' + (s.repliesLastHour || 0) + '.');
        lines.push('التوكنات اليوم: ' + (s.tokensToday || 0) + ' من ' + (cfg.dailyTokenBudget || 0) + '.');
        autoEls.status.appendChild(h('b', { text: 'الحالة: ' + head }));
        lines.forEach(function (t) { autoEls.status.appendChild(h('small', { dir: 'auto', text: t })); });
      }
    }
    if (autoEls.log) {
      UI.clear(autoEls.log);
      if (s) {
        var log = Array.isArray(s.log) ? s.log.slice(0, 30) : [];
        if (!log.length) autoEls.log.appendChild(h('div', { class: 'meta', text: 'لا توجد أحداث بعد.' }));
        log.forEach(function (e) { autoEls.log.appendChild(logEntry(e)); });
      }
    }
  }

  /* Refreshes the status every 10 seconds while the settings screen is open and the app is in front. */
  function startAuto() {
    stopAuto();
    autoTimer = setInterval(function () { if (!window.__paused && !document.hidden) refreshAuto(); }, 10000);
  }

  function stopAuto() {
    if (autoTimer !== null) { clearInterval(autoTimer); autoTimer = null; }
  }

  // ------------------------------------------------------------------ first-run setup
  function buildOnboard() {
    els.onb = h('div', { class: 'onb' });
    return h('div', { class: 'screen', id: 'onboard', hidden: true }, els.onb);
  }

  function finishOnboard() {
    set('onboarded', true);
    show('chat');
  }

  function renderOnboard() {
    if (!st) return;
    var o = els.onb, s = st;
    UI.clear(o);
    function head(n, title, lead) {
      if (n) {
        o.appendChild(h('div', { class: 'count', text: 'الخطوة ' + n + ' من 2' }));
        o.appendChild(h('div', { class: 'meter' }, h('i', { style: 'width:' + (n * 50) + '%' })));
      }
      o.appendChild(h('h2', { text: title }));
      o.appendChild(h('p', { class: 'lead', text: lead }));
    }
    var acts = h('div', { class: 'acts' });
    if (onbStep === 0) {
      head(0, 'أخبره بما تريد، وهو ينفّذه على هاتفك', 'اكتب أمراً مثل «افتح واتساب وأرسل لأحمد أنني في الطريق»، فيفتح المساعد التطبيق ويضغط ويكتب بدلاً عنك.');
      o.appendChild(h('div', { class: 'card' }, [h('b', { text: 'ما الذي يخرج من هاتفك؟' }), h('p', { text: 'أثناء تنفيذ أمرك فقط، تُرسَل نصوص العناصر الظاهرة على الشاشة، ولقطة لها عند الحاجة، إلى Claude عبر مفتاحك الخاص. خارج تنفيذ الأوامر لا يُرسَل شيء.' })]));
      o.appendChild(h('div', { class: 'card' }, [h('b', { text: 'القرار يبقى لك' }), h('p', { text: 'يسألك قبل أي دفع أو حذف، وزر الإيقاف ظاهر فوق الشاشة طوال التنفيذ.' })]));
      acts.appendChild(h('button', { class: 'btn block', text: 'ابدأ الإعداد', onclick: function () { onbStep = 1; renderOnboard(); } }));
    } else if (onbStep === 1) {
      head(1, 'فعّل خدمة إمكانية الوصول', 'هذه الخدمة هي ما يسمح للمساعد برؤية الشاشة والضغط عليها. من دونها لا يستطيع فعل شيء.');
      o.appendChild(h('ol', null, [
        h('li', { text: 'اضغط «فتح إعدادات إمكانية الوصول» بالأسفل.' }),
        h('li', null, ['اختر «مساعد الهاتف».', h('small', { text: 'تجده تحت «التطبيقات المثبّتة» أو «الخدمات التي تم تنزيلها».' })]),
        h('li', { text: 'شغّل المفتاح ثم اضغط «السماح».' })
      ]));
      o.appendChild(h('details', { class: 'more' }, [
        h('summary', { text: 'ظهرت رسالة «إعداد محظور»؟' }),
        h('ol', null, [
          h('li', { text: 'أغلق الرسالة.' }),
          h('li', null, [h('button', { class: 'link', text: 'افتح صفحة التطبيق في الإعدادات', onclick: function () { call('openAppInfo'); } }), '.']),
          h('li', { text: 'اضغط النقاط الثلاث ⋮ أعلى الصفحة، ثم «السماح بالإعدادات المحظورة».' }),
          h('li', { text: 'ارجع إلى هنا وأعد تفعيل الخدمة.' })
        ])
      ]));
      o.appendChild(h('div', { class: 'live' + (s.service ? ' ok' : '') }, [h('i'), h('span', { text: s.service ? 'الخدمة تعمل'
        : s.serviceEnabled ? 'الخدمة مفعّلة لكنها لا تعمل. أطفئ «مساعد الهاتف» ثم شغّله من جديد.' : 'الخدمة لم تُفعَّل بعد' })]));
      if (s.service) acts.appendChild(h('button', { class: 'btn block', text: 'التالي', onclick: function () { onbStep = 2; renderOnboard(); } }));
      else acts.appendChild(h('button', { class: 'btn block', text: 'فتح إعدادات إمكانية الوصول', onclick: function () { call('openAccessibility'); } }));
      acts.appendChild(h('button', { class: 'btn quiet block', text: 'ليس الآن', onclick: function () { onbStep = 2; renderOnboard(); } }));
    } else if (onbStep === 2) {
      head(2, 'أضف مفتاح Claude API', 'المفتاح يبدأ بـ sk-ant- ويُحفظ على هاتفك فقط. كل أمر تنفّذه يُخصم من رصيد هذا المفتاح.');
      if (s.hasKey) {
        o.appendChild(h('div', { class: 'live ok' }, [h('i'), h('span', { text: 'المفتاح محفوظ' })]));
        acts.appendChild(h('button', { class: 'btn block', text: 'التالي', onclick: function () { onbStep = 3; renderOnboard(); } }));
      } else {
        var kf = keyField('margin-top:1.2rem', !!els.onbKeyShown, function (v) { els.onbKeyShown = v; }), input = kf.input;
        var err = h('div', { class: 'err' });
        var testing = s.keyTest && s.keyTest.state === 'testing';
        if (s.keyTest && s.keyTest.state === 'error') err.textContent = s.keyTest.message;
        o.appendChild(input);
        o.appendChild(kf.toggle);
        o.appendChild(err);
        o.appendChild(h('div', null, keyPageLink()));
        var go = h('button', { class: 'btn block', text: testing ? 'جارٍ التحقق…' : 'تحقّق واحفظ', disabled: testing, onclick: function () {
          var k = input.value.trim();
          if (!k) { err.textContent = 'الصق المفتاح أولاً.'; return; }
          els.onbKey = k;
          call('saveKey', k);
          poll();
        } });
        if (els.onbKey) input.value = els.onbKey;
        input.addEventListener('input', function () { els.onbKey = input.value; });
        acts.appendChild(go);
        acts.appendChild(h('button', { class: 'btn quiet block', text: 'ليس الآن', onclick: function () { onbStep = 3; renderOnboard(); } }));
      }
    } else {
      var ready = s.service && s.hasKey;
      head(0, ready ? 'كل شيء جاهز' : 'يمكنك إكمال الإعداد لاحقاً', ready ? 'ابدأ بأمر بسيط مثل «كم نسبة البطارية؟» لترى كيف يعمل.' : 'لن ينفّذ المساعد أي أمر قبل تفعيل الخدمة وإضافة المفتاح. ستجد التذكير أعلى شاشة المحادثة.');
      o.appendChild(h('ul', null, [
        h('li', null, ['الزر العائم', h('small', { text: 'يظهر فوق كل التطبيقات. اضغطه لترسل أمراً يخصّ الشاشة التي أمامك.' })]),
        h('li', null, ['شريط التنفيذ', h('small', { text: 'يظهر أثناء العمل ويعرض الخطوة الحالية، وفيه زر الإيقاف.' })]),
        h('li', null, ['الإعدادات', h('small', { text: 'منها تختار النموذج، ومتى يسألك، والتطبيقات المحظورة عليه.' })])
      ]));
      acts.appendChild(h('button', { class: 'btn block', text: 'افتح المحادثة', onclick: finishOnboard }));
    }
    o.appendChild(h('div', { class: 'grow' }));
    o.appendChild(acts);
    els.onbSig = onbSig(s);
  }

  function onbSig(s) {
    return [onbStep, s.service, s.serviceEnabled, s.hasKey, s.keyTest ? s.keyTest.state + (s.keyTest.message || '') : ''].join('|');
  }

  // ------------------------------------------------------------------ view switching and state
  function show(v) {
    view = v;
    closeSheet();
    els.chat.hidden = v !== 'chat';
    els.settings.hidden = v !== 'settings';
    els.onboard.hidden = v !== 'onboard';
    if (v === 'settings') { els.page.scrollTop = 0; renderSettings(true); startAuto(); }
    else stopAuto();
    if (v === 'onboard') renderOnboard();
    if (v === 'chat') { els.log.scrollTop = els.log.scrollHeight; grow(); }
  }

  function applyLook() {
    if (!st) return;
    var d = UI.look(st.settings, st.systemDark);
    if (d !== dark) { dark = d; call('bars', d); }
  }

  function apply(s) {
    if (boot !== null && s.boot !== boot) { last = 0; resetLog(); boot = s.boot; return poll(); }
    boot = s.boot;
    st = s;
    applyLook();
    var added = 0;
    (s.events || []).forEach(function (e) { if (e.id > last) { addEvent(e); last = e.id; added++; } });
    if (!view) {
      if (!s.settings.onboarded) { onbStep = 0; show("onboard"); }
      else show('chat');
    }
    updateChat(s, added);
    updateKeySheet(s);
    if (testOut && s.selfTest && s.selfTest.state === 'done') testOut.textContent = s.selfTest.message;
    if (s.bgTest) {
      var fin = s.bgTest.state === 'pass' || s.bgTest.state === 'fail';
      // a result from before this screen was opened is old news, unless it is only moments old
      if (bgSeen === null) bgSeen = fin && Date.now() - s.bgTest.at < 600000 ? 0 : s.bgTest.at;
      var fresh = fin && s.bgTest.at !== bgSeen;
      if (fresh) {
        bgSeen = s.bgTest.at;
        if (!bg && view !== 'onboard') openBackground();
      }
      if (bg && bg.sig !== bgSig(s)) openBackground();      // e.g. back from the battery page with the permission given
      showBg(s);
      if (fresh && bg) bg.out.scrollIntoView(false);     // the answer the user is waiting for, not the steps above it
    }
    if (view === 'settings' && !sheet) renderSettings(false);
    if (view === 'onboard' && els.onbSig !== onbSig(s)) {
      if (onbStep === 2 && s.hasKey && els.onbKey) { els.onbKey = ''; onbStep = 3; }
      renderOnboard();
    }
  }

  function poll() {
    var s = UI.json(call('state', last), null);
    if (s) apply(s);
  }

  // called by the app
  window.onVoice = function (text) {
    if (!text) return;
    var t = els.input;
    t.value = (t.value ? t.value.replace(/\s+$/, '') + ' ' : '') + text;
    grow();
  };
  window.__back = function () {
    if (sheet) { closeSheet(); return true; }
    if (view === 'settings') { show('chat'); return true; }
    if (view === 'onboard' && onbStep > 0) { onbStep--; renderOnboard(); return true; }
    return false;
  };
  window.__refresh = function () { poll(); if (view === 'settings') refreshAuto(); };

  els.chat = buildChat();
  els.settings = buildSettings();
  els.onboard = buildOnboard();
  els.chat.hidden = true;
  app.appendChild(els.chat);
  app.appendChild(els.settings);
  app.appendChild(els.onboard);
  grow();
  poll();
  setInterval(function () { if (!window.__paused && !document.hidden) poll(); }, 650);
})();
