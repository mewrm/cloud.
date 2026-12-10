package cat.mewrm.cloud;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import cat.narezany.margyt.plugin.MargyPlugin;

import java.util.Locale;

/**
 * Cloud for MargyT: a white cloud with a glow in the colour of the interface.
 *
 *  - counts how long TikTok is on screen and shows it as numbers and bars (the cloud at the end of the settings opens the window);
 *  - the self-control: when the chosen time is up, the cloud rises from the bottom of the screen and asks whether to take a break.
 *    It is OFF until the person switches it on;
 *  - an assistant that answers questions (with the person's own AI key) and suggests what to type into the TikTok search.
 *
 * Rules the plugin keeps, as the other mewrm plugins do: every hook, listener and timer step is wrapped in try/catch; it adds at
 * most two views (the cloud in the settings and the self-control cloud) and removes them on pause and stop; it never takes
 * focus and never touches TikTok's own classes; the timer runs only while the app is on screen; no network except the
 * question to the AI service the person chose, and only after the person asked it.
 */
public class Cloud extends MargyPlugin {
    static final String VERSION = "1.0.0";
    private static final String TAG = "Cloud";
    private static final String CARD_TAG = "mewrm.cloud.card";
    private static final String BUBBLE_TAG = "mewrm.cloud.bubble";

    private static final long TICK_MS = 15000L;
    private static final long TICK_LITE_MS = 30000L;
    private static final long MINI_REFRESH_MS = 30000L;

    static Cloud self;

    private Context app;
    private Store store;
    private Usage usage;
    private final Limit limit = new Limit();
    private Handler main;
    private Activity host;
    private ViewGroup content;
    private View card;          // the cloud at the end of the settings (inline or floating)
    private TextView cardLine;
    private boolean cardFloating;
    private View bubble;
    private Panel panel;
    private int attachTries;
    private long lastMini;
    private int ticks;

    private final Runnable tickRun = new Runnable() {
        @Override
        public void run() {
            try {
                tick();
            } catch (Throwable t) {
                fail("tick", t);
            }
            reschedule();
        }
    };

    private final Runnable attachRun = new Runnable() {
        @Override
        public void run() {
            try {
                tryAttachCard();
            } catch (Throwable t) {
                fail("attach", t);
            }
        }
    };

    // ---- helpers used everywhere -------------------------------------------------

    static void fail(String where, Throwable t) {
        Bridge.error(where, t);
        try {
            Log.w(TAG, where + ": " + t);
        } catch (Throwable ignored) {
            // nothing sensible left to do
        }
    }

    static View.OnClickListener click(final Runnable r) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    r.run();
                } catch (Throwable t) {
                    fail("click", t);
                }
            }
        };
    }

    static View.OnLongClickListener longClick(final Runnable r) {
        return new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                try {
                    r.run();
                } catch (Throwable t) {
                    fail("longClick", t);
                }
                return true;
            }
        };
    }

    /** The self-control settings changed: forget the postponement and redraw. */
    static void limitChanged() {
        Cloud c = self;
        if (c == null) return;
        try {
            c.limit.reset();
            c.publishState();
            if (c.store != null && !c.store.limitOn()) c.hideBubble();
            c.refreshCard(true);
        } catch (Throwable t) {
            fail("limitChanged", t);
        }
    }

    static void clearUsage() {
        Cloud c = self;
        if (c == null || c.store == null) return;
        try {
            c.store.clearUsage();
            c.usage = new Usage(c.store, null);
            if (c.host != null) c.usage.resume(System.currentTimeMillis());
            c.refreshCard(true);
        } catch (Throwable t) {
            fail("clearUsage", t);
        }
    }

    /** "Show the cloud now" from the self-control page. */
    static void preview() {
        final Cloud c = self;
        if (c == null || c.main == null) return;
        c.main.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    c.showBubble(true);
                } catch (Throwable t) {
                    fail("preview", t);
                }
            }
        }, 300L);
    }

    /** A few lines for the report: where the cloud sits and what the timer did. */
    static String diag() {
        Cloud c = self;
        if (c == null) return "";
        return "Облачко в настройках: " + (c.card == null ? "нет" : (c.cardFloating ? "плавающее" : "в конце списка"))
                + "\nШагов таймера: " + c.ticks + "\n";
    }

    /** SafeNet asked, through the shared board, to open the window. */
    static void fromBridge() {
        final Cloud c = self;
        if (c == null || c.main == null) return;
        c.main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    c.openPanel(Panel.TAB_SETTINGS);
                } catch (Throwable t) {
                    fail("fromBridge", t);
                }
            }
        });
    }

    // ---- hooks -------------------------------------------------------------------

    @Override
    public void onStart(Context c) {
        try {
            self = this;
            main = new Handler(Looper.getMainLooper());
            if (c != null) {
                app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
                store = new Store(app);
                usage = new Usage(store, null);
                Bridge.init(app);
                publishState();
            }
        } catch (Throwable t) {
            fail("onStart", t);
        }
    }

    @Override
    public void onActivityResumed(Activity a) {
        try {
            detach(false);
            if (a == null || a.isFinishing()) return;
            ensure(a);
            if (usage == null) return;
            usage.resume(System.currentTimeMillis());
            if (Bridge.broken()) return;
            host = a;
            View root = a.findViewById(android.R.id.content);
            content = root instanceof FrameLayout ? (ViewGroup) root : null;
            attachTries = 0;
            if (content != null && store.handleOn() && wantCard(a)) {
                removeTagged(content, CARD_TAG, 0);
                main.postDelayed(attachRun, 350L);
            }
            reschedule();
        } catch (Throwable t) {
            fail("onActivityResumed", t);
            try {
                detach(true);
            } catch (Throwable ignored) {
                // give up quietly
            }
        }
    }

    @Override
    public void onActivityPaused(Activity a) {
        try {
            detach(true);
        } catch (Throwable t) {
            fail("onActivityPaused", t);
        }
    }

    @Override
    public void onStop() {
        try {
            detach(true);
            Handler h = main;
            if (h != null) h.removeCallbacksAndMessages(null);
            if (usage != null) usage.flush(System.currentTimeMillis());
        } catch (Throwable t) {
            fail("onStop", t);
        }
    }

    private void ensure(Activity a) {
        if (main == null) main = new Handler(Looper.getMainLooper());
        if (store == null) {
            app = a.getApplicationContext() != null ? a.getApplicationContext() : a;
            store = new Store(app);
            usage = new Usage(store, null);
            Bridge.init(app);
            publishState();
        }
        self = this;
    }

    /** Takes our views away. When pausing, the time stops counting too. */
    private void detach(boolean pausing) {
        Handler h = main;
        if (h != null) {
            h.removeCallbacks(tickRun);
            h.removeCallbacks(attachRun);
        }
        hideBubble();
        removeCard();
        Panel p = panel;
        panel = null;
        if (p != null) p.dismiss();
        if (pausing && usage != null) usage.pause(System.currentTimeMillis());
        host = null;
        content = null;
    }

    // ---- timer -------------------------------------------------------------------

    private void reschedule() {
        Handler h = main;
        if (h == null || host == null) return;
        h.removeCallbacks(tickRun);
        h.postDelayed(tickRun, Bridge.lite() ? TICK_LITE_MS : TICK_MS);
    }

    private void tick() {
        Activity a = host;
        if (a == null || store == null || usage == null) return;
        long t0 = System.nanoTime();
        ticks++;
        long now = System.currentTimeMillis();
        usage.flush(now);
        if (Bridge.broken()) return;
        if (now - lastMini >= MINI_REFRESH_MS) {
            lastMini = now;
            refreshCard(false);
        }
        if (bubble == null && store.limitOn() && !a.isFinishing() && canInterrupt(a)) {
            if (limit.due(true, store.limitMode(), store.limitMinutes(), usage.todaySec(now), usage.sessionSec(now), now)) {
                showBubble(false);
            }
        }
        Bridge.timed(System.nanoTime() - t0);
    }

    /** Not while the person types, not over the settings, not over our own window. */
    private boolean canInterrupt(Activity a) {
        if (panel != null && panel.isShowing()) return false;
        if (wantCard(a)) return false;
        View f = a.getCurrentFocus();
        return !(f instanceof EditText);
    }

    private void publishState() {
        if (store == null) return;
        Bridge.state(store.limitOn()
                ? "самоконтроль включён: " + Limit.duration(store.limitMinutes() * 60L) + (store.limitMode() == Store.MODE_SESSION ? " за заход" : " в день")
                : "самоконтроль выключен");
    }

    // ---- the cloud at the end of the settings ------------------------------------

    private static boolean wantCard(Activity a) {
        String n = a.getClass().getName().toLowerCase(Locale.ROOT);
        return n.contains("setting") || n.contains("margy") || n.contains("plugin");
    }

    private Look look(Activity a) {
        return new Look(a, store);
    }

    private int glowLayers() {
        return Bridge.lite() ? 3 : 7;
    }

    /** Puts the cloud into the settings list (after its last row) or, when the list cannot take it, as a small floating cloud. */
    private void tryAttachCard() {
        Activity a = host;
        ViewGroup root = content;
        if (a == null || root == null || store == null || card != null || Bridge.broken() || !store.handleOn()) return;
        ViewGroup column = findColumn(root);
        attachTries++;
        if (column == null && attachTries < 3 && main != null) {
            // the screen may still be building its list
            main.postDelayed(attachRun, attachTries == 1 ? 1100L : 2500L);
            return;
        }
        Look lk = look(a);
        if (column != null) {
            CloudView cv = buildCard(a, lk, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            int m = lk.dp(10);
            lp.setMargins(m, lk.dp(8), m, lk.dp(28));
            column.addView(cv, lp);
            card = cv;
            cardFloating = false;
        } else {
            CloudView cv = buildCard(a, lk, true);
            int pos = store.handlePos();
            int g = pos == Store.POS_RIGHT ? Gravity.BOTTOM | Gravity.END : (pos == Store.POS_LEFT ? Gravity.BOTTOM | Gravity.START : Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, g);
            lp.setMargins(lk.dp(6), 0, lk.dp(6), lk.dp(56));
            root.addView(cv, lp);
            card = cv;
            cardFloating = true;
        }
        refreshCard(true);
    }

    /** The vertical column inside the biggest scroll view of the screen, if it is a plain LinearLayout. A list that recycles its rows cannot take an extra row. */
    private ViewGroup findColumn(ViewGroup root) {
        ViewGroup best = null;
        int bestArea = 0;
        int[] budget = {400};
        View[] stack = new View[64];
        int[] depth = new int[64];
        int sp = 0;
        stack[sp] = root;
        depth[sp++] = 0;
        while (sp > 0 && budget[0] > 0) {
            sp--;
            View v = stack[sp];
            int d = depth[sp];
            budget[0]--;
            if (v instanceof ScrollView && v.isShown() && ((ScrollView) v).getChildCount() == 1) {
                View child = ((ScrollView) v).getChildAt(0);
                if (child instanceof LinearLayout && ((LinearLayout) child).getOrientation() == LinearLayout.VERTICAL) {
                    int area = v.getWidth() * v.getHeight();
                    if (area > bestArea) {
                        bestArea = area;
                        best = (ViewGroup) child;
                    }
                }
                continue;
            }
            if (v instanceof ViewGroup && d < 14) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount() && sp < stack.length; i++) {
                    stack[sp] = g.getChildAt(i);
                    depth[sp++] = d + 1;
                }
            }
        }
        return best;
    }

    private CloudView buildCard(final Activity a, Look lk, boolean floating) {
        int glow = lk.dp(floating ? 10 : 16);
        int lift = lk.dp(floating ? 12 : 16);
        CloudView cv = new CloudView(a, lk.accent, glow, glowLayers(), lift);
        cv.setTag(CARD_TAG);
        cv.setClickable(true);
        cv.setContentDescription("Облако: статистика и помощник");
        cv.setPadding(glow + lk.dp(floating ? 14 : 20), glow + lift + lk.dp(floating ? 2 : 4), glow + lk.dp(floating ? 14 : 20), glow + lk.dp(floating ? 8 : 12));

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(a);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(a);
        title.setText("Облако");
        title.setTextColor(0xFF201A19);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, (floating ? 14 : 17) * lk.textScale);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        texts.addView(title);
        TextView line = new TextView(a);
        line.setTextColor(0xFF6B5E5B);
        line.setTextSize(TypedValue.COMPLEX_UNIT_SP, (floating ? 11.5f : 13) * lk.textScale);
        line.setSingleLine(true);
        texts.addView(line);
        cardLine = line;
        row.addView(texts, new LinearLayout.LayoutParams(floating ? ViewGroup.LayoutParams.WRAP_CONTENT : 0, ViewGroup.LayoutParams.WRAP_CONTENT, floating ? 0f : 1f));
        TextView arrow = new TextView(a);
        arrow.setText("›");
        arrow.setTextColor(lk.accent);
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        arrow.setPadding(lk.dp(12), 0, 0, 0);
        row.addView(arrow);
        cv.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (!floating) {
            ((FrameLayout.LayoutParams) row.getLayoutParams()).width = ViewGroup.LayoutParams.MATCH_PARENT;
        }
        cv.setOnClickListener(click(new Runnable() {
            @Override
            public void run() {
                openPanel(Panel.TAB_TODAY);
            }
        }));
        return cv;
    }

    private void refreshCard(boolean force) {
        TextView t = cardLine;
        if (t == null || card == null || usage == null || store == null) return;
        try {
            long now = System.currentTimeMillis();
            String s = "Сегодня " + Limit.shortDuration(usage.todaySec(now)) + " · "
                    + (store.limitOn() ? "лимит " + Limit.shortDuration(store.limitMinutes() * 60L) : "самоконтроль выключен");
            if (force || !s.contentEquals(t.getText())) t.setText(s);
        } catch (Throwable e) {
            fail("refreshCard", e);
        }
    }

    private void removeCard() {
        View c = card;
        card = null;
        cardLine = null;
        if (c != null) {
            try {
                if (c.getParent() instanceof ViewGroup) ((ViewGroup) c.getParent()).removeView(c);
            } catch (Throwable t) {
                fail("removeCard", t);
            }
        }
    }

    private static void removeTagged(View v, String tag, int depth) {
        if (!(v instanceof ViewGroup) || depth > 14) return;
        ViewGroup g = (ViewGroup) v;
        for (int i = g.getChildCount() - 1; i >= 0; i--) {
            View c = g.getChildAt(i);
            if (tag.equals(c.getTag())) g.removeViewAt(i);
            else removeTagged(c, tag, depth + 1);
        }
    }

    // ---- the self-control cloud --------------------------------------------------

    private void showBubble(boolean preview) {
        final Activity a = host;
        ViewGroup root = content;
        if (a == null || root == null || store == null || usage == null || bubble != null || a.isFinishing()) return;
        if (!preview && !canInterrupt(a)) return;
        final long now = System.currentTimeMillis();
        long used = store.limitMode() == Store.MODE_SESSION ? usage.sessionSec(now) : usage.todaySec(now);
        Look lk = look(a);
        int glow = lk.dp(24);
        int lift = lk.dp(30);
        CloudView cv = new CloudView(a, lk.accent, glow, glowLayers(), lift);
        cv.setTag(BUBBLE_TAG);
        cv.setClickable(true);
        cv.setPadding(glow + lk.dp(14), glow + lift + lk.dp(6), glow + lk.dp(14), glow + lk.dp(14));

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView head = new TextView(a);
        head.setText("Время отдохнуть");
        head.setTextColor(0xFF201A19);
        head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18 * lk.textScale);
        head.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        head.setGravity(Gravity.CENTER);
        col.addView(head);
        TextView msg = new TextView(a);
        msg.setText(Limit.message(store.limitMode(), used, store.limitMinutes(), limit.shownCount()));
        msg.setTextColor(0xFF4A3F3C);
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14 * lk.textScale);
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(0, lk.dp(6), 0, lk.dp(12));
        col.addView(msg);

        LinearLayout btns = new LinearLayout(a);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        final int snooze = store.snoozeMinutes();
        btns.addView(bubbleButton(a, lk, "Ещё " + snooze + " мин", false, new Runnable() {
            @Override
            public void run() {
                limit.snooze(System.currentTimeMillis(), snooze);
                hideBubble();
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        second.leftMargin = lk.dp(8);
        btns.addView(bubbleButton(a, lk, "Закрыть TikTok", true, new Runnable() {
            @Override
            public void run() {
                limit.snooze(System.currentTimeMillis(), snooze);
                hideBubble();
                try {
                    a.moveTaskToBack(true);
                } catch (Throwable t) {
                    fail("moveTaskToBack", t);
                }
            }
        }), second);
        col.addView(btns, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView ideas = new TextView(a);
        ideas.setText("Чем заняться вместо ленты?");
        ideas.setTextColor(lk.accent);
        ideas.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13 * lk.textScale);
        ideas.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        ideas.setGravity(Gravity.CENTER);
        ideas.setPadding(lk.dp(8), lk.dp(12), lk.dp(8), lk.dp(2));
        ideas.setClickable(true);
        ideas.setOnClickListener(click(new Runnable() {
            @Override
            public void run() {
                limit.snooze(System.currentTimeMillis(), snooze);
                hideBubble();
                openPanel(Panel.TAB_HELPER);
            }
        }));
        col.addView(ideas);
        cv.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int screenW = a.getResources().getDisplayMetrics().widthPixels;
        int w = Math.min(screenW - lk.dp(8), lk.dp(380));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = lk.dp(64);
        bubble = cv;
        root.addView(cv, lp);
        limit.noteShown();
        if (!preview) limit.snooze(now, 2);
        if (!Bridge.lite()) {
            try {
                cv.setAlpha(0f);
                cv.setTranslationY(lk.dp(28));
                cv.animate().alpha(1f).translationY(0f).setDuration(260L).start();
            } catch (Throwable t) {
                cv.setAlpha(1f);
                cv.setTranslationY(0f);
            }
        }
    }

    private TextView bubbleButton(Activity a, Look lk, String text, boolean filled, Runnable r) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13 * lk.textScale);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setPadding(lk.dp(10), lk.dp(11), lk.dp(10), lk.dp(11));
        if (filled) {
            t.setTextColor(lk.onAccent);
            t.setBackground(lk.box(lk.accent, lk.rButton, false));
        } else {
            t.setTextColor(0xFF201A19);
            t.setBackground(lk.box(Look.alpha(lk.accent, 0x26), lk.rButton, false));
        }
        t.setClickable(true);
        t.setContentDescription(text);
        t.setOnClickListener(click(r));
        return t;
    }

    private void hideBubble() {
        View b = bubble;
        bubble = null;
        if (b != null) {
            try {
                if (b.getParent() instanceof ViewGroup) ((ViewGroup) b.getParent()).removeView(b);
            } catch (Throwable t) {
                fail("hideBubble", t);
            }
        }
    }

    // ---- the window --------------------------------------------------------------

    private void openPanel(int tab) {
        Activity a = host;
        if (a == null || a.isFinishing() || store == null || usage == null) return;
        if (panel != null && panel.isShowing()) return;
        Panel p = new Panel(a, store, usage, tab);
        p.onClose(new Runnable() {
            @Override
            public void run() {
                panel = null;
                publishState();
                // the look or the cloud settings may have changed: draw the cloud again
                Activity h = host;
                if (h != null && content != null) {
                    removeCard();
                    attachTries = 0;
                    if (store.handleOn() && wantCard(h)) tryAttachCard();
                }
            }
        });
        panel = p;
        p.show();
    }
}
