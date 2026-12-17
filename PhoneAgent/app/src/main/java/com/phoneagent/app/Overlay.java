package com.phoneagent.app;

import android.animation.ObjectAnimator;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.ActionMode;
import android.view.ContextThemeWrapper;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.phoneagent.app.core.Guard;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
final class Overlay {
    private static final int COBALT = -14399530;
    private static final int INK = -233629142;
    private static final ActionMode.Callback NO_MENU = new ActionMode.Callback() { // from class: com.phoneagent.app.Overlay.9
        @Override // android.view.ActionMode.Callback
        public boolean onCreateActionMode(ActionMode actionMode, Menu menu) {
            return false;
        }

        @Override // android.view.ActionMode.Callback
        public boolean onPrepareActionMode(ActionMode actionMode, Menu menu) {
            return false;
        }

        @Override // android.view.ActionMode.Callback
        public boolean onActionItemClicked(ActionMode actionMode, MenuItem menuItem) {
            return false;
        }

        @Override // android.view.ActionMode.Callback
        public void onDestroyActionMode(ActionMode actionMode) {
        }
    };
    private static final int RED = -3132372;
    private static final int SAFFRON = -870085;
    static final String TARGET_NAME = "phone-agent-touch-test";
    private View bubble;
    private WindowManager.LayoutParams bubbleLp;
    private View card;
    private WindowManager.LayoutParams cardLp;
    private final float density;
    private final Engine engine;
    private Typeface face;
    private LinearLayout pill;
    private WindowManager.LayoutParams pillLp;
    private volatile Rect pillRect;
    private TextView pillText;
    private ObjectAnimator pulse;
    private View sheet;
    private EditText sheetInput;
    private String sheetMode;
    private final AgentService svc;
    private final WindowManager wm;
    private volatile boolean working;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable dropCard = new Runnable() { // from class: com.phoneagent.app.Overlay.1
        @Override // java.lang.Runnable
        public void run() {
            Overlay.this.removeCard();
        }
    };
    private final Runnable refreshLater = new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
            Overlay.this.refresh();
        }
    };
    private volatile boolean screenRegistered;
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override // android.content.BroadcastReceiver
        public void onReceive(Context context, Intent intent) {
            String action = intent == null ? null : intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                Overlay.this.main.removeCallbacks(Overlay.this.refreshLater);
                // The keyguard may report "unlocked" during the lock delay, so hide on every screen off.
                Overlay.this.onMain(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        Overlay.this.removeBubble();
                        if ("command".equals(Overlay.this.sheetMode)) {
                            Overlay.this.removeSheet();
                        }
                    }
                });
            } else if (Intent.ACTION_SCREEN_ON.equals(action) || Intent.ACTION_USER_PRESENT.equals(action)) {
                Overlay.this.refresh();
                Overlay.this.main.removeCallbacks(Overlay.this.refreshLater);
                Overlay.this.main.postDelayed(Overlay.this.refreshLater, 800L);
                if (Intent.ACTION_USER_PRESENT.equals(action)) {
                    Overlay.this.engine.unlocked();
                }
            }
        }
    };

    Overlay(AgentService agentService, Engine engine) {
        this.svc = agentService;
        this.engine = engine;
        this.wm = (WindowManager) agentService.getSystemService("window");
        this.density = agentService.getResources().getDisplayMetrics().density;
        try {
            this.face = Typeface.createFromAsset(agentService.getAssets(), "ui/fonts/IBMPlexSansArabic-Medium.ttf");
        } catch (RuntimeException e) {
            this.face = null;
        }
        try {
            IntentFilter intentFilter = new IntentFilter();
            intentFilter.addAction(Intent.ACTION_SCREEN_ON);
            intentFilter.addAction(Intent.ACTION_SCREEN_OFF);
            intentFilter.addAction(Intent.ACTION_USER_PRESENT);
            if (Build.VERSION.SDK_INT >= 33) {
                agentService.registerReceiver(this.screenReceiver, intentFilter, Context.RECEIVER_EXPORTED);
            } else {
                agentService.registerReceiver(this.screenReceiver, intentFilter);
            }
            this.screenRegistered = true;
        } catch (RuntimeException e2) {
            Engine.note("screen receiver: " + e2);
        }
    }

    /** True while the lock screen is showing: the bubble must not let anyone start a command from it. */
    boolean locked() {
        try {
            KeyguardManager keyguardManager = (KeyguardManager) this.svc.getSystemService(Context.KEYGUARD_SERVICE);
            return keyguardManager != null && keyguardManager.isKeyguardLocked();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public int dp(float f) {
        return Math.round(this.density * f);
    }

    private void onMain(Runnable runnable) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            this.main.post(wrap(runnable));
        } else {
            safely(runnable);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void safely(Runnable runnable) {
        try {
            runnable.run();
        } catch (RuntimeException e) {
            Engine.note("overlay: " + e);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static Runnable wrap(final Runnable runnable) {
        return new Runnable() { // from class: com.phoneagent.app.Overlay.2
            @Override // java.lang.Runnable
            public void run() {
                Overlay.safely(runnable);
            }
        };
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static GradientDrawable shape(int i, float f) {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(i);
        gradientDrawable.setCornerRadius(f);
        return gradientDrawable;
    }

    private TextView text(String str, float f, int i) {
        TextView textView = new TextView(this.svc);
        textView.setText(str);
        textView.setTextColor(i);
        textView.setTextSize(2, f);
        textView.setIncludeFontPadding(false);
        if (this.face != null) {
            textView.setTypeface(this.face);
        }
        return textView;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public WindowManager.LayoutParams params(int i, int i2) {
        WindowManager.LayoutParams layoutParams = new WindowManager.LayoutParams(i, i2, 2032, 264, -3);
        layoutParams.setTitle("Phone Agent");
        return layoutParams;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void drop(View view) {
        if (view != null) {
            try {
                this.wm.removeViewImmediate(view);
            } catch (RuntimeException e) {
                Engine.note("removeView: " + e);
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showBubble() {
        if (this.bubble == null) {
            final ImageView imageView = new ImageView(this.svc);
            imageView.setImageResource(R.drawable.ic_mark);
            GradientDrawable gradientDrawable = new GradientDrawable();
            gradientDrawable.setShape(1);
            gradientDrawable.setColor(COBALT);
            gradientDrawable.setStroke(dp(1.5f), 1728053247);
            imageView.setBackground(gradientDrawable);
            int dp = dp(13.0f);
            imageView.setPadding(dp, dp, dp, dp);
            imageView.setContentDescription("مساعد الهاتف: أمر سريع");
            final int dp2 = dp(52.0f);
            final WindowManager.LayoutParams params = params(dp2, dp2);
            params.gravity = 51;
            DisplayMetrics displayMetrics = this.svc.getResources().getDisplayMetrics();
            int bubbleX = this.engine.prefs.bubbleX();
            int bubbleY = this.engine.prefs.bubbleY();
            if (bubbleX < 0 || bubbleY < 0 || bubbleX > displayMetrics.widthPixels - dp2 || bubbleY > displayMetrics.heightPixels - dp2) {
                bubbleX = (displayMetrics.widthPixels - dp2) - dp(6.0f);
                bubbleY = (int) (displayMetrics.heightPixels * 0.62f);
            }
            params.x = bubbleX;
            params.y = bubbleY;
            final int scaledTouchSlop = ViewConfiguration.get(this.svc).getScaledTouchSlop();
            imageView.setOnTouchListener(new View.OnTouchListener() { // from class: com.phoneagent.app.Overlay.3
                float downX;
                float downY;
                boolean dragging;
                int startX;
                int startY;

                @Override // android.view.View.OnTouchListener
                public boolean onTouch(View view, MotionEvent motionEvent) {
                    switch (motionEvent.getActionMasked()) {
                        case 0:
                            this.downX = motionEvent.getRawX();
                            this.downY = motionEvent.getRawY();
                            this.startX = params.x;
                            this.startY = params.y;
                            this.dragging = false;
                            return true;
                        case Guard.DESTRUCTIVE /* 1 */:
                            if (this.dragging) {
                                DisplayMetrics displayMetrics2 = Overlay.this.svc.getResources().getDisplayMetrics();
                                params.x = params.x + (dp2 / 2) < displayMetrics2.widthPixels / 2 ? Overlay.this.dp(6.0f) : (displayMetrics2.widthPixels - dp2) - Overlay.this.dp(6.0f);
                                try {
                                    Overlay.this.wm.updateViewLayout(imageView, params);
                                } catch (RuntimeException e) {
                                }
                                Overlay.this.engine.prefs.saveBubble(params.x, params.y);
                            } else {
                                view.performClick();
                            }
                            return true;
                        case Guard.MONEY /* 2 */:
                            float rawX = motionEvent.getRawX() - this.downX;
                            float rawY = motionEvent.getRawY() - this.downY;
                            if (!this.dragging && Math.abs(rawX) < scaledTouchSlop && Math.abs(rawY) < scaledTouchSlop) {
                                return true;
                            }
                            this.dragging = true;
                            DisplayMetrics displayMetrics3 = Overlay.this.svc.getResources().getDisplayMetrics();
                            params.x = Math.max(0, Math.min(displayMetrics3.widthPixels - dp2, ((int) rawX) + this.startX));
                            params.y = Math.max(Overlay.this.dp(24.0f), Math.min((displayMetrics3.heightPixels - dp2) - Overlay.this.dp(24.0f), ((int) rawY) + this.startY));
                            try {
                                Overlay.this.wm.updateViewLayout(imageView, params);
                            } catch (RuntimeException e2) {
                            }
                            return true;
                        default:
                            return false;
                    }
                }
            });
            imageView.setOnClickListener(new View.OnClickListener() { // from class: com.phoneagent.app.Overlay.4
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                    if (Overlay.this.locked()) {
                        Overlay.this.removeBubble();
                        return;
                    }
                    Overlay.this.engine.openPrompt("command", "");
                }
            });
            this.wm.addView(imageView, params);
            this.bubble = imageView;
            this.bubbleLp = params;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void removeBubble() {
        drop(this.bubble);
        this.bubble = null;
        this.bubbleLp = null;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void place(WindowManager.LayoutParams layoutParams) {
        boolean z = !"bottom".equals(this.engine.prefs.text("pillPos"));
        layoutParams.gravity = (z ? 48 : 80) | 1;
        layoutParams.y = z ? dp(46.0f) : dp(112.0f);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showPill() {
        if (this.pill == null) {
            LinearLayout linearLayout = new LinearLayout(this.svc);
            linearLayout.setOrientation(0);
            linearLayout.setGravity(16);
            linearLayout.setLayoutDirection(1);
            linearLayout.setBackground(shape(INK, dp(24.0f)));
            linearLayout.setPaddingRelative(dp(16.0f), dp(6.0f), dp(6.0f), dp(6.0f));
            View view = new View(this.svc);
            GradientDrawable gradientDrawable = new GradientDrawable();
            gradientDrawable.setShape(1);
            gradientDrawable.setColor(SAFFRON);
            view.setBackground(gradientDrawable);
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(dp(9.0f), dp(9.0f));
            layoutParams.setMarginEnd(dp(9.0f));
            linearLayout.addView(view, layoutParams);
            try {
                this.pulse = ObjectAnimator.ofFloat(view, "alpha", 1.0f, 0.25f);
                this.pulse.setDuration(750L);
                this.pulse.setRepeatMode(2);
                this.pulse.setRepeatCount(-1);
                this.pulse.start();
            } catch (RuntimeException e) {
                this.pulse = null;
            }
            this.pillText = text("يبدأ العمل…", 14.0f, -1);
            this.pillText.setSingleLine(true);
            this.pillText.setEllipsize(TextUtils.TruncateAt.END);
            this.pillText.setMaxWidth((int) (this.svc.getResources().getDisplayMetrics().widthPixels * 0.56f));
            linearLayout.addView(this.pillText, new LinearLayout.LayoutParams(-2, -2));
            TextView text = text("إيقاف", 14.0f, -1);
            text.setBackground(shape(RED, dp(18.0f)));
            text.setPadding(dp(16.0f), dp(8.0f), dp(16.0f), dp(8.0f));
            text.setContentDescription("إيقاف المساعد");
            text.setOnClickListener(new View.OnClickListener() { // from class: com.phoneagent.app.Overlay.5
                @Override // android.view.View.OnClickListener
                public void onClick(View view2) {
                    if (!Overlay.this.svc.gesturing()) {
                        if (Overlay.this.pillText != null) {
                            Overlay.this.pillText.setText("جارٍ الإيقاف…");
                        }
                        Overlay.this.engine.stop();
                        return;
                    }
                    Engine.note("a tap sent by the assistant landed on the stop button; ignored");
                }
            });
            LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-2, -2);
            layoutParams2.setMarginStart(dp(12.0f));
            linearLayout.addView(text, layoutParams2);
            WindowManager.LayoutParams params = params(-2, -2);
            if (this.engine.prefs.flag("keepScreenOn")) {
                params.flags |= 128;
            }
            place(params);
            linearLayout.addOnLayoutChangeListener(new View.OnLayoutChangeListener() { // from class: com.phoneagent.app.Overlay.6
                @Override // android.view.View.OnLayoutChangeListener
                public void onLayoutChange(View view2, int i, int i2, int i3, int i4, int i5, int i6, int i7, int i8) {
                    int[] iArr = new int[2];
                    view2.getLocationOnScreen(iArr);
                    Overlay.this.pillRect = new Rect(iArr[0], iArr[1], iArr[0] + view2.getWidth(), iArr[1] + view2.getHeight());
                }
            });
            this.wm.addView(linearLayout, params);
            this.pill = linearLayout;
            this.pillLp = params;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void removePill() {
        if (this.pulse != null) {
            try {
                this.pulse.cancel();
            } catch (RuntimeException e) {
            }
            this.pulse = null;
        }
        drop(this.pill);
        this.pill = null;
        this.pillText = null;
        this.pillLp = null;
        this.pillRect = null;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showCard(String str, boolean z) {
        removeCard();
        LinearLayout linearLayout = new LinearLayout(this.svc);
        linearLayout.setOrientation(0);
        linearLayout.setGravity(16);
        linearLayout.setLayoutDirection(1);
        linearLayout.setBackground(shape(INK, dp(20.0f)));
        linearLayout.setPaddingRelative(dp(16.0f), dp(12.0f), dp(6.0f), dp(12.0f));
        View view = new View(this.svc);
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setShape(1);
        gradientDrawable.setColor(z ? -30080 : -7362305);
        view.setBackground(gradientDrawable);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(dp(10.0f), dp(10.0f));
        layoutParams.setMarginEnd(dp(10.0f));
        linearLayout.addView(view, layoutParams);
        TextView text = text(str, 14.5f, -1);
        text.setMaxLines(4);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setLineSpacing(dp(3.0f), 1.0f);
        linearLayout.addView(text, new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView text2 = text("✕", 15.0f, -855638017);
        text2.setPadding(dp(14.0f), dp(8.0f), dp(14.0f), dp(8.0f));
        text2.setContentDescription("إغلاق");
        text2.setOnClickListener(new View.OnClickListener() { // from class: com.phoneagent.app.Overlay.7
            @Override // android.view.View.OnClickListener
            public void onClick(View view2) {
                Overlay.this.removeCard();
            }
        });
        linearLayout.addView(text2, new LinearLayout.LayoutParams(-2, -2));
        linearLayout.setOnClickListener(new View.OnClickListener() { // from class: com.phoneagent.app.Overlay.8
            @Override // android.view.View.OnClickListener
            public void onClick(View view2) {
                Overlay.this.removeCard();
                Overlay.this.engine.openChat();
            }
        });
        WindowManager.LayoutParams params = params(this.svc.getResources().getDisplayMetrics().widthPixels - dp(28.0f), -2);
        place(params);
        this.wm.addView(linearLayout, params);
        this.card = linearLayout;
        this.cardLp = params;
        this.main.postDelayed(this.dropCard, Math.max(3, Math.min(60, this.engine.prefs.number("resultSeconds"))) * 1000);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void removeCard() {
        this.main.removeCallbacks(this.dropCard);
        drop(this.card);
        this.card = null;
        this.cardLp = null;
    }

    private TextView button(String str, int i) {
        TextView text = text(str, 15.0f, -1);
        text.setGravity(17);
        text.setBackground(shape(i, dp(14.0f)));
        text.setPadding(dp(14.0f), dp(12.0f), dp(14.0f), dp(12.0f));
        return text;
    }

    private static LinearLayout.LayoutParams wide(int i) {
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = i;
        return layoutParams;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void sheetCancel() {
        String str = this.sheetMode;
        removeSheet();
        if (!"confirm".equals(str)) {
            if ("ask".equals(str)) {
                this.engine.answer("", "أُغلق السؤال دون رد");
                return;
            }
            return;
        }
        this.engine.answer("no", "لا");
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showSheet(String str, String str2) {
        String str3;
        String str4;
        removeSheet();
        final boolean equals = "confirm".equals(str);
        final boolean equals2 = "ask".equals(str);
        boolean z = equals || equals2;
        LinearLayout linearLayout = new LinearLayout(this.svc) { // from class: com.phoneagent.app.Overlay.10
            @Override // android.view.ViewGroup, android.view.View
            public boolean dispatchKeyEvent(KeyEvent keyEvent) {
                if (keyEvent.getKeyCode() != 4) {
                    return super.dispatchKeyEvent(keyEvent);
                }
                if (keyEvent.getAction() != 1) {
                    return true;
                }
                Overlay.this.sheetCancel();
                return true;
            }
        };
        linearLayout.setOrientation(1);
        linearLayout.setLayoutDirection(1);
        linearLayout.setBackground(shape(INK, dp(22.0f)));
        linearLayout.setPadding(dp(18.0f), dp(16.0f), dp(18.0f), dp(16.0f));
        if (equals) {
            str3 = "موافقتك مطلوبة";
        } else {
            str3 = equals2 ? "المساعد يسألك" : "ماذا تريد أن أفعل؟";
        }
        linearLayout.addView(text(str3, z ? 13.0f : 16.5f, z ? -1275068417 : -1), wide(0));
        if (!z) {
            str2 = "سأبدأ من الشاشة التي أمامك الآن.";
        } else if (str2 == null) {
            str2 = "";
        }
        TextView text = text(str2, z ? 15.5f : 13.5f, z ? -1 : -1275068417);
        text.setLineSpacing(dp(4.0f), 1.0f);
        text.setMaxLines(10);
        text.setEllipsize(TextUtils.TruncateAt.END);
        linearLayout.addView(text, wide(dp(6.0f)));
        final EditText editText = equals ? null : new EditText(new ContextThemeWrapper(this.svc, android.R.style.Theme_Material));
        if (editText != null) {
            editText.setTextColor(-1);
            editText.setHintTextColor(-1929379841);
            editText.setHint(equals2 ? "اكتب ردّك…" : "اكتب أمرك…");
            editText.setTextSize(2, 15.5f);
            if (this.face != null) {
                editText.setTypeface(this.face);
            }
            editText.setBackground(shape(654311423, dp(14.0f)));
            editText.setPadding(dp(14.0f), dp(11.0f), dp(14.0f), dp(11.0f));
            editText.setInputType(147457);
            editText.setMinLines(1);
            editText.setMaxLines(4);
            editText.setGravity(8388659);
            editText.setImeOptions(301989888);
            editText.setCustomSelectionActionModeCallback(NO_MENU);
            if (Build.VERSION.SDK_INT >= 23) {
                editText.setCustomInsertionActionModeCallback(NO_MENU);
            }
            linearLayout.addView(editText, wide(dp(12.0f)));
        }
        final TextView text2 = text("", 13.5f, -19285);
        text2.setVisibility(8);
        linearLayout.addView(text2, wide(dp(8.0f)));
        LinearLayout linearLayout2 = new LinearLayout(this.svc);
        linearLayout2.setOrientation(0);
        linearLayout2.setLayoutDirection(1);
        if (equals) {
            str4 = "نعم، نفّذ";
        } else {
            str4 = equals2 ? "إرسال" : "تنفيذ";
        }
        TextView button = button(str4, COBALT);
        TextView button2 = button(equals ? "لا" : "إلغاء", 872415231);
        linearLayout2.addView(button, new LinearLayout.LayoutParams(0, -2, 1.0f));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        layoutParams.setMarginStart(dp(10.0f));
        linearLayout2.addView(button2, layoutParams);
        linearLayout.addView(linearLayout2, wide(dp(12.0f)));
        button.setOnClickListener(new View.OnClickListener() { // from class: com.phoneagent.app.Overlay.11
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                if (equals) {
                    Overlay.this.removeSheet();
                    Overlay.this.engine.answer("yes", "نعم");
                    return;
                }
                String trim = editText.getText().toString().trim();
                if (trim.length() != 0) {
                    if (equals2) {
                        Overlay.this.removeSheet();
                        Overlay.this.engine.answer(trim, trim);
                        return;
                    }
                    if (Overlay.this.locked()) {
                        Overlay.this.removeSheet();
                        return;
                    }
                    String start = Overlay.this.engine.start(trim, "bubble");
                    if (start.length() <= 0) {
                        Overlay.this.removeSheet();
                    } else {
                        text2.setText(start);
                        text2.setVisibility(0);
                    }
                }
            }
        });
        button2.setOnClickListener(new View.OnClickListener() { // from class: com.phoneagent.app.Overlay.12
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                Overlay.this.sheetCancel();
            }
        });
        WindowManager.LayoutParams params = params(Math.min(this.svc.getResources().getDisplayMetrics().widthPixels - dp(24.0f), dp(480.0f)), -2);
        params.flags |= 32;
        if (editText != null) {
            params.flags &= -9;
            params.softInputMode = 53;
        }
        boolean z2 = (this.pill == null || "bottom".equals(this.engine.prefs.text("pillPos"))) ? false : true;
        params.gravity = 49;
        params.y = dp(z2 ? 108.0f : 56.0f);
        this.wm.addView(linearLayout, params);
        this.sheet = linearLayout;
        this.sheetMode = str;
        this.sheetInput = editText;
        if (editText != null) {
            editText.requestFocus();
            this.main.postDelayed(wrap(new Runnable() { // from class: com.phoneagent.app.Overlay.13
                @Override // java.lang.Runnable
                public void run() {
                    InputMethodManager inputMethodManager;
                    if (Overlay.this.sheetInput == editText && (inputMethodManager = (InputMethodManager) Overlay.this.svc.getSystemService("input_method")) != null) {
                        inputMethodManager.showSoftInput(editText, 1);
                    }
                }
            }), 280L);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void removeSheet() {
        if (this.sheet != null) {
            try {
                InputMethodManager inputMethodManager = (InputMethodManager) this.svc.getSystemService("input_method");
                if (inputMethodManager != null && this.sheetInput != null) {
                    inputMethodManager.hideSoftInputFromWindow(this.sheetInput.getWindowToken(), 0);
                }
            } catch (RuntimeException e) {
                Engine.note("hide keyboard: " + e);
            }
            drop(this.sheet);
            this.sheet = null;
            this.sheetInput = null;
            this.sheetMode = null;
        }
    }

    static final class Target {
        volatile int clicks;
        volatile int touches;
        volatile View view;
        volatile int x;
        volatile int y;

        Target() {
        }
    }

    Target addTarget() {
        final Target target = new Target();
        final CountDownLatch countDownLatch = new CountDownLatch(1);
        this.main.post(wrap(new Runnable() { // from class: com.phoneagent.app.Overlay.14
            @Override // java.lang.Runnable
            public void run() {
                try {
                    final View view = new View(Overlay.this.svc);
                    view.setBackground(Overlay.shape(1428441046, Overlay.this.dp(8.0f)));
                    view.setContentDescription(Overlay.TARGET_NAME);
                    view.setOnTouchListener(new View.OnTouchListener() { // from class: com.phoneagent.app.Overlay.14.1
                        @Override // android.view.View.OnTouchListener
                        public boolean onTouch(View view2, MotionEvent motionEvent) {
                            if (motionEvent.getActionMasked() == 0) {
                                target.touches++;
                                return true;
                            }
                            return true;
                        }
                    });
                    view.setOnClickListener(new View.OnClickListener() { // from class: com.phoneagent.app.Overlay.14.2
                        @Override // android.view.View.OnClickListener
                        public void onClick(View view2) {
                            target.clicks++;
                        }
                    });
                    DisplayMetrics displayMetrics = Overlay.this.svc.getResources().getDisplayMetrics();
                    WindowManager.LayoutParams params = Overlay.this.params(Overlay.this.dp(52.0f), Overlay.this.dp(16.0f));
                    params.gravity = 51;
                    params.x = Math.round(displayMetrics.widthPixels * 0.24f);
                    params.y = Overlay.this.dp(3.0f);
                    if (Build.VERSION.SDK_INT >= 28) {
                        params.layoutInDisplayCutoutMode = 1;
                    }
                    Overlay.this.wm.addView(view, params);
                    target.view = view;
                    Overlay.this.main.postDelayed(Overlay.wrap(new Runnable() { // from class: com.phoneagent.app.Overlay.14.3
                        @Override // java.lang.Runnable
                        public void run() {
                            try {
                                int[] iArr = new int[2];
                                view.getLocationOnScreen(iArr);
                                int width = view.getWidth() > 0 ? view.getWidth() : Overlay.this.dp(52.0f);
                                int height = view.getHeight() > 0 ? view.getHeight() : Overlay.this.dp(16.0f);
                                target.x = (width / 2) + iArr[0];
                                target.y = (height / 2) + iArr[1];
                            } finally {
                                countDownLatch.countDown();
                            }
                        }
                    }), 220L);
                } catch (RuntimeException e) {
                    Engine.note("touch test square: " + e);
                    countDownLatch.countDown();
                }
            }
        }));
        try {
            countDownLatch.await(2000L, TimeUnit.MILLISECONDS);
            Thread.sleep(120L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (target.view == null || target.y <= 0) {
            dropTarget(target);
            return null;
        }
        return target;
    }

    void dropTarget(final Target target) {
        if (target != null) {
            onMain(new Runnable() { // from class: com.phoneagent.app.Overlay.15
                @Override // java.lang.Runnable
                public void run() {
                    Overlay.this.drop(target.view);
                    target.view = null;
                }
            });
        }
    }

    void sheet(final String str, final String str2) {
        onMain(new Runnable() { // from class: com.phoneagent.app.Overlay.16
            @Override // java.lang.Runnable
            public void run() {
                Overlay.this.showSheet(str, str2);
            }
        });
    }

    void dropSheet() {
        onMain(new Runnable() { // from class: com.phoneagent.app.Overlay.17
            @Override // java.lang.Runnable
            public void run() {
                Overlay.this.removeSheet();
            }
        });
    }

    void card(final String str, final boolean z) {
        onMain(new Runnable() { // from class: com.phoneagent.app.Overlay.18
            @Override // java.lang.Runnable
            public void run() {
                if (str != null && str.length() > 0 && !Overlay.this.engine.chatVisible()) {
                    Overlay.this.showCard(str, z);
                }
            }
        });
    }

    void refresh() {
        onMain(new Runnable() { // from class: com.phoneagent.app.Overlay.19
            @Override // java.lang.Runnable
            public void run() {
                if ((!Overlay.this.engine.prefs.flag("bubble") || Overlay.this.working || Overlay.this.engine.chatVisible() || Overlay.this.locked()) ? false : true) {
                    Overlay.this.showBubble();
                } else {
                    Overlay.this.removeBubble();
                }
                if (Overlay.this.engine.chatVisible()) {
                    Overlay.this.removeCard();
                }
                if (Overlay.this.pill != null && Overlay.this.pillLp != null) {
                    Overlay.this.place(Overlay.this.pillLp);
                    if (Overlay.this.engine.prefs.flag("keepScreenOn")) {
                        Overlay.this.pillLp.flags |= 128;
                    } else {
                        Overlay.this.pillLp.flags &= -129;
                    }
                    Overlay.this.wm.updateViewLayout(Overlay.this.pill, Overlay.this.pillLp);
                }
            }
        });
    }

    void taskStarted() {
        this.working = true;
        onMain(new Runnable() { // from class: com.phoneagent.app.Overlay.20
            @Override // java.lang.Runnable
            public void run() {
                Overlay.this.removeCard();
                Overlay.this.removeBubble();
                Overlay.this.showPill();
            }
        });
    }

    void status(int i, final String str) {
        onMain(new Runnable() { // from class: com.phoneagent.app.Overlay.21
            @Override // java.lang.Runnable
            public void run() {
                if (Overlay.this.pillText != null && str != null) {
                    Overlay.this.pillText.setText(str);
                }
            }
        });
    }

    void taskEnded(final String str, final boolean z) {
        this.working = false;
        onMain(new Runnable() { // from class: com.phoneagent.app.Overlay.22
            @Override // java.lang.Runnable
            public void run() {
                Overlay.this.removePill();
                Overlay.this.removeSheet();
                if (str != null && str.length() > 0) {
                    Overlay.this.showCard(str, z);
                }
                if (Overlay.this.engine.prefs.flag("bubble") && !Overlay.this.engine.chatVisible() && !Overlay.this.locked()) {
                    Overlay.this.showBubble();
                }
            }
        });
    }

    void removeAll() {
        this.main.removeCallbacks(this.refreshLater);
        if (this.screenRegistered) {
            this.screenRegistered = false;
            try {
                this.svc.unregisterReceiver(this.screenReceiver);
            } catch (RuntimeException e) {
                Engine.note("screen receiver: " + e);
            }
        }
        onMain(new Runnable() { // from class: com.phoneagent.app.Overlay.23
            @Override // java.lang.Runnable
            public void run() {
                Overlay.this.removeSheet();
                Overlay.this.removeCard();
                Overlay.this.removePill();
                Overlay.this.removeBubble();
            }
        });
    }

    boolean inTheWay(int i, int i2) {
        Rect rect = this.pillRect;
        return rect != null && rect.contains(i, i2);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void ghostOne(View view, WindowManager.LayoutParams layoutParams, boolean z) {
        if (view != null && layoutParams != null) {
            layoutParams.alpha = z ? 0.0f : 1.0f;
            if (z) {
                layoutParams.flags |= 16;
            } else {
                layoutParams.flags &= -17;
            }
            this.wm.updateViewLayout(view, layoutParams);
        }
    }

    void ghost(final boolean z) {
        final CountDownLatch countDownLatch = new CountDownLatch(1);
        Runnable runnable = new Runnable() { // from class: com.phoneagent.app.Overlay.24
            @Override // java.lang.Runnable
            public void run() {
                try {
                    Overlay.this.ghostOne(Overlay.this.pill, Overlay.this.pillLp, z);
                    Overlay.this.ghostOne(Overlay.this.card, Overlay.this.cardLp, z);
                    Overlay.this.ghostOne(Overlay.this.bubble, Overlay.this.bubbleLp, z);
                } finally {
                    countDownLatch.countDown();
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            safely(runnable);
            return;
        }
        this.main.post(wrap(runnable));
        try {
            countDownLatch.await(600L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
