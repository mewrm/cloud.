package cat.mewrm.cloud;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.os.Build;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * The Cloud window: today's numbers, the assistant, the self-control and the settings. It is a separate window (a Dialog), so it
 * never sits inside TikTok's own views. Everything is drawn in the margy t look (style, theme, accent).
 */
final class Panel {
    static final int TAB_TODAY = 0, TAB_HELPER = 1, TAB_LIMIT = 2, TAB_SETTINGS = 3;

    private static final String[] TAB_NAMES = {"Сегодня", "Помощник", "Самоконтроль", "Настройки"};
    private static final String[] DAYS = {"", "вс", "пн", "вт", "ср", "чт", "пт", "сб"};
    private static final int[] SWATCHES = {
        0xFFE0806F, 0xFFFF9A3C, 0xFFF2C14E, 0xFF8FD1B1, 0xFF4DB6AC, 0xFF5AA9FF, 0xFFB79CFF, 0xFFFF7EB6, 0xFFFF5A5F,
    };
    private static final String[][] QUICK = {
        {"😴 Как уснуть", "Помоги уснуть: я лежу и не могу заснуть"},
        {"🍳 Что приготовить", "Помоги придумать, что приготовить на ужин"},
        {"🏃 Зарядка", "Предложи лёгкую зарядку на 10 минут"},
        {"📚 Сосредоточиться", "Как мне сосредоточиться и начать заниматься?"},
        {"🌿 Успокоиться", "Мне тревожно, помоги успокоиться"},
        {"💡 Чем заняться", "Мне скучно, чем заняться вместо ленты?"},
    };

    /** The conversation lives only while the app runs and is never written to disk. */
    private static final List<Ai.Msg> CHAT = new ArrayList<Ai.Msg>();

    private final Activity a;
    private final Store store;
    private final Usage usage;
    private Look look;
    private Dialog dialog;
    private FrameLayout body;
    private LinearLayout tabs;
    private int tab;
    private Runnable onClose;

    private LinearLayout chatCol;
    private ScrollView chatScroll;
    private EditText input;
    private TextView sendBtn;
    private boolean waiting;

    Panel(Activity a, Store store, Usage usage, int tab) {
        this.a = a;
        this.store = store;
        this.usage = usage;
        this.tab = tab;
    }

    Panel onClose(Runnable r) {
        onClose = r;
        return this;
    }

    boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }

    void show() {
        if (a.isFinishing()) return;
        dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout holder = new FrameLayout(a);
        dialog.setContentView(holder);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                try {
                    if (onClose != null) onClose.run();
                } catch (Throwable t) {
                    Cloud.fail("panel.close", t);
                }
            }
        });
        look = new Look(a, store);
        holder.addView(buildRoot(), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        styleWindow();
        dialog.show();
    }

    void dismiss() {
        try {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        } catch (Throwable t) {
            Cloud.fail("panel.dismiss", t);
        }
        dialog = null;
    }

    private void styleWindow() {
        Window w = dialog.getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(look.sheetBg());
        int screenH = a.getResources().getDisplayMetrics().heightPixels;
        int screenW = a.getResources().getDisplayMetrics().widthPixels;
        w.setLayout(Math.min(screenW, look.dp(640)), Math.min(look.dp(680), Math.round(screenH * 0.88f)));
        w.setGravity(Gravity.BOTTOM);
        w.setDimAmount(0.45f);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (look.style == Store.STYLE_GLASS && Build.VERSION.SDK_INT >= 31 && !Bridge.lite()) {
            try {
                w.setBackgroundBlurRadius(look.dp(28));
            } catch (Throwable t) {
                // the glass is simply see-through without blur
            }
        }
    }

    // ---- frame ---------------------------------------------------------------------

    private View buildRoot() {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(look.dp(16), look.dp(14), look.dp(16), look.dp(10));

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView cloud = label("☁", 22, look.accent, false);
        head.addView(cloud, lp(-2, -2, 0, 0, look.dp(8), 0));
        LinearLayout titles = new LinearLayout(a);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(label("Облако", 18, look.text, true));
        titles.addView(label("версия " + Cloud.VERSION + " · " + look.styleName(), 11, look.sub, false));
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = label("✕", 18, look.sub, false);
        close.setPadding(look.dp(12), look.dp(6), look.dp(4), look.dp(6));
        close.setClickable(true);
        close.setContentDescription("Закрыть");
        close.setOnClickListener(Cloud.click(new Runnable() {
            @Override
            public void run() {
                dismiss();
            }
        }));
        head.addView(close);
        root.addView(head, lp(-1, -2, 0, 0, 0, look.dp(10)));

        tabs = new LinearLayout(a);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(tabs, lp(-1, -2, 0, 0, 0, look.dp(10)));
        body = new FrameLayout(a);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        showTab(tab);
        return root;
    }

    private void showTab(int t) {
        tab = t;
        tabs.removeAllViews();
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int idx = i;
            boolean on = i == t;
            TextView b = label(TAB_NAMES[i], 12.5f, on ? look.onAccent : look.text, true);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setPadding(look.dp(4), look.dp(9), look.dp(4), look.dp(9));
            b.setBackground(on ? look.box(look.accent, look.rChip, false) : look.box(look.chip, look.rChip, false));
            b.setClickable(true);
            b.setOnClickListener(Cloud.click(new Runnable() {
                @Override
                public void run() {
                    showTab(idx);
                }
            }));
            tabs.addView(b, lp(0, -2, i == 0 ? 0 : look.dp(6), 0, 0, 0, 1f));
        }
        body.removeAllViews();
        View v;
        if (t == TAB_HELPER) v = buildHelper();
        else if (t == TAB_LIMIT) v = scroll(buildLimit());
        else if (t == TAB_SETTINGS) v = scroll(buildSettings());
        else v = scroll(buildToday());
        body.addView(v, new FrameLayout.LayoutParams(-1, -1));
    }

    private ScrollView scroll(View child) {
        ScrollView s = new ScrollView(a);
        s.setFillViewport(false);
        s.setVerticalScrollBarEnabled(false);
        s.addView(child, new ViewGroup.LayoutParams(-1, -2));
        return s;
    }

    // ---- today ---------------------------------------------------------------------

    private View buildToday() {
        long now = System.currentTimeMillis();
        LinearLayout col = column();
        long today = usage.todaySec(now);
        long avg = usage.averageSec(now, 7);
        Usage.Day day = usage.day(usage.key(now));

        LinearLayout hero = card();
        hero.addView(label("Сегодня в TikTok", 12, look.sub, false));
        hero.addView(label(Limit.duration(today), 34, look.text, true));
        String cmp;
        if (avg <= 0 || today < 60) cmp = "Данные копятся с первого запуска плагина.";
        else if (today > avg + 300) cmp = "На " + Limit.duration(today - avg) + " больше, чем обычно (" + Limit.duration(avg) + ").";
        else if (today + 300 < avg) cmp = "На " + Limit.duration(avg - today) + " меньше, чем обычно (" + Limit.duration(avg) + ").";
        else cmp = "Примерно как обычно (" + Limit.duration(avg) + " в день).";
        hero.addView(label(cmp, 13, look.sub, false), lp(-1, -2, 0, look.dp(2), 0, 0));
        col.addView(hero, lp(-1, -2, 0, 0, 0, look.dp(10)));

        LinearLayout week = card();
        week.addView(label("Последние 7 дней", 13, look.text, true));
        List<Usage.Day> list = usage.lastDays(now, 7);
        long[] vals = new long[list.size()];
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            vals[i] = list.get(i).sec;
            names[i] = DAYS[Math.max(1, Math.min(7, usage.weekday(list.get(i).key)))];
        }
        BarsView bars = new BarsView(a, look.accent, Look.alpha(look.accent, 0x70), look.sub);
        bars.set(vals, names, vals.length - 1, store.limitOn() && store.limitMode() == Store.MODE_DAY ? store.limitMinutes() * 60L : -1);
        week.addView(bars, lp(-1, -2, 0, look.dp(6), 0, 0));
        col.addView(week, lp(-1, -2, 0, 0, 0, look.dp(10)));

        LinearLayout facts = card();
        facts.addView(fact("Открытий сегодня", String.valueOf(day.opens)));
        facts.addView(fact("Самый долгий заход", day.maxSession > 0 ? Limit.duration(day.maxSession) : "—"));
        int peak = usage.peakHour(now, 7);
        facts.addView(fact("Чаще всего ты в TikTok", peak < 0 ? "—" : String.format(java.util.Locale.ROOT, "около %02d:00", peak)));
        if (store.limitOn()) {
            int streak = usage.streakWithin(now, store.limitMinutes(), 30);
            facts.addView(fact("Дней подряд в лимите", String.valueOf(streak)));
        }
        col.addView(facts, lp(-1, -2, 0, 0, 0, look.dp(10)));

        LinearLayout hours = card();
        hours.addView(label("В какие часы (за неделю)", 13, look.text, true));
        long[] hs = usage.hoursSum(now, 7);
        String[] hl = new String[24];
        for (int i = 0; i < 24; i++) hl[i] = i % 6 == 0 ? String.valueOf(i) : "";
        BarsView hb = new BarsView(a, look.accent, look.accent, look.sub);
        hb.set(hs, hl, -1, -1);
        hours.addView(hb, lp(-1, -2, 0, look.dp(6), 0, 0));
        col.addView(hours, lp(-1, -2, 0, 0, 0, look.dp(10)));

        col.addView(label("Считается время, пока TikTok открыт на экране: ленту, сообщения и профиль плагин не различает. Данные хранятся только на телефоне.",
                11, look.sub, false), lp(-1, -2, look.dp(4), 0, look.dp(4), look.dp(8)));
        return col;
    }

    private View fact(String name, String value) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, look.dp(5), 0, look.dp(5));
        TextView n = label(name, 13, look.sub, false);
        row.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(label(value, 14, look.text, true));
        return row;
    }

    // ---- assistant -----------------------------------------------------------------

    private View buildHelper() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);

        chatScroll = new ScrollView(a);
        chatScroll.setVerticalScrollBarEnabled(false);
        chatCol = new LinearLayout(a);
        chatCol.setOrientation(LinearLayout.VERTICAL);
        chatScroll.addView(chatCol, new ViewGroup.LayoutParams(-1, -2));
        col.addView(chatScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        HorizontalScrollView chipsScroll = new HorizontalScrollView(a);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(a);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < QUICK.length; i++) {
            final String q = QUICK[i][1];
            TextView c = label(QUICK[i][0], 13, look.text, false);
            c.setPadding(look.dp(12), look.dp(8), look.dp(12), look.dp(8));
            c.setBackground(look.box(look.chip, look.rChip, true));
            c.setClickable(true);
            c.setOnClickListener(Cloud.click(new Runnable() {
                @Override
                public void run() {
                    send(q);
                }
            }));
            chips.addView(c, lp(-2, -2, 0, 0, look.dp(6), 0));
        }
        chipsScroll.addView(chips);
        col.addView(chipsScroll, lp(-1, -2, 0, look.dp(6), 0, look.dp(6)));

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        input = new EditText(a);
        input.setHint("Спроси что угодно…");
        input.setHintTextColor(look.sub);
        input.setTextColor(look.text);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15 * look.textScale);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMaxLines(4);
        input.setPadding(look.dp(14), look.dp(10), look.dp(14), look.dp(10));
        input.setBackground(look.box(look.chip, look.rButton, true));
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));
        sendBtn = label("➤", 18, look.onAccent, true);
        sendBtn.setGravity(Gravity.CENTER);
        sendBtn.setBackground(look.circle(look.accent, 0, 0));
        sendBtn.setClickable(true);
        sendBtn.setContentDescription("Отправить");
        sendBtn.setOnClickListener(Cloud.click(new Runnable() {
            @Override
            public void run() {
                String t = input.getText().toString().trim();
                if (t.length() > 0) send(t);
            }
        }));
        row.addView(sendBtn, lp(look.dp(44), look.dp(44), look.dp(8), 0, 0, 0));
        col.addView(row);

        renderChat();
        return col;
    }

    private void renderChat() {
        if (chatCol == null) return;
        chatCol.removeAllViews();
        if (CHAT.isEmpty()) {
            LinearLayout hello = card();
            hello.addView(label("Привет! Я Облако ☁", 15, look.text, true));
            String s = store.hasKey()
                    ? "Спроси про сон, еду, учёбу, спорт или просто «чем заняться». Отвечу и подскажу, что вписать в поиск TikTok, чтобы найти подходящие видео."
                    : "Пока нет ключа ИИ, я могу подсказать, что вписать в поиск TikTok. Чтобы я отвечал словами, добавь ключ в «Настройки».";
            hello.addView(label(s, 13, look.sub, false), lp(-1, -2, 0, look.dp(4), 0, 0));
            chatCol.addView(hello, lp(-1, -2, 0, look.dp(4), 0, look.dp(8)));
        }
        for (int i = 0; i < CHAT.size(); i++) addBubble(CHAT.get(i));
        if (waiting) {
            TextView t = label("Облако думает…", 13, look.sub, false);
            t.setPadding(look.dp(10), look.dp(4), 0, look.dp(8));
            chatCol.addView(t);
        }
        scrollDown();
    }

    private void addBubble(Ai.Msg m) {
        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(m.user ? Gravity.END : Gravity.START);
        String shown = m.user ? m.text : Ai.withoutSearches(m.text);
        if (shown.length() > 0) {
            TextView t = label(shown, 14.5f, m.user ? look.onAccent : look.text, false);
            t.setPadding(look.dp(14), look.dp(10), look.dp(14), look.dp(10));
            t.setBackground(m.user ? look.box(look.accent, look.rCard, false) : look.box(look.card, look.rCard, true));
            t.setTextIsSelectable(false);
            wrap.addView(t, lp(-2, -2, 0, 0, 0, 0));
        }
        if (!m.user) {
            List<String> qs = Ai.searches(m.text);
            if (qs.isEmpty() && shown.length() == 0) qs = new ArrayList<String>();
            for (int i = 0; i < qs.size(); i++) wrap.addView(searchButton(qs.get(i)), lp(-2, -2, 0, look.dp(5), 0, 0));
        }
        LinearLayout.LayoutParams p = lp(-1, -2, 0, 0, 0, look.dp(8));
        chatCol.addView(wrap, p);
        if (m.user) {
            wrap.setPadding(look.dp(40), 0, 0, 0);
        } else {
            wrap.setPadding(0, 0, look.dp(24), 0);
        }
    }

    private View searchButton(final String q) {
        TextView b = label("🔎 " + q, 13, look.accent, true);
        b.setPadding(look.dp(12), look.dp(8), look.dp(12), look.dp(8));
        b.setBackground(look.box(Look.alpha(look.accent, 0x22), look.rChip, true));
        b.setClickable(true);
        b.setContentDescription("Искать в TikTok: " + q);
        b.setOnClickListener(Cloud.click(new Runnable() {
            @Override
            public void run() {
                Search.open(a, q);
            }
        }));
        b.setOnLongClickListener(Cloud.longClick(new Runnable() {
            @Override
            public void run() {
                Search.copy(a, q, "Запрос скопирован");
            }
        }));
        return b;
    }

    private void scrollDown() {
        final ScrollView s = chatScroll;
        if (s == null) return;
        s.post(new Runnable() {
            @Override
            public void run() {
                try {
                    s.fullScroll(View.FOCUS_DOWN);
                } catch (Throwable t) {
                    Cloud.fail("scroll", t);
                }
            }
        });
    }

    private void send(String text) {
        if (waiting) {
            toast("Подожди, я ещё отвечаю на прошлый вопрос.");
            return;
        }
        CHAT.add(new Ai.Msg(true, text));
        while (CHAT.size() > 40) CHAT.remove(0);
        if (input != null) input.setText("");
        if (!store.hasKey()) {
            List<String> qs = Search.offline(text);
            StringBuilder sb = new StringBuilder();
            if (qs.isEmpty()) {
                sb.append("Не смог придумать запрос. Напиши, что ищешь, одним-двумя словами.");
            } else {
                sb.append("Без ключа ИИ я не пишу ответ, но вот что можно вписать в поиск TikTok:");
                for (int i = 0; i < qs.size(); i++) sb.append("\nПОИСК: ").append(qs.get(i));
            }
            CHAT.add(new Ai.Msg(false, sb.toString()));
            renderChat();
            return;
        }
        waiting = true;
        renderChat();
        long now = System.currentTimeMillis();
        String stats = store.sendStats() ? statsLine(now) : "";
        Calendar c = Calendar.getInstance();
        String when = String.format(java.util.Locale.ROOT, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        final Panel self = this;
        Ai.ask(store, CHAT, "сейчас " + when, stats, new Ai.Done() {
            @Override
            public void ok(String reply) {
                CHAT.add(new Ai.Msg(false, reply));
                waiting = false;
                if (self.isShowing() && self.tab == TAB_HELPER) renderChat();
            }

            @Override
            public void fail(String why) {
                waiting = false;
                CHAT.add(new Ai.Msg(false, why));
                if (self.isShowing() && self.tab == TAB_HELPER) renderChat();
            }
        });
    }

    private String statsLine(long now) {
        long today = usage.todaySec(now);
        long avg = usage.averageSec(now, 7);
        return "сегодня " + Limit.duration(today) + ", обычно " + Limit.duration(avg) + " в день";
    }

    // ---- self-control --------------------------------------------------------------

    private View buildLimit() {
        LinearLayout col = column();
        LinearLayout c1 = card();
        c1.addView(label("Облачко самоконтроля", 15, look.text, true));
        c1.addView(label("Когда время в TikTok дойдёт до лимита, внизу экрана появится облачко с мягким напоминанием. Выключено, пока ты сам не включишь.",
                12.5f, look.sub, false), lp(-1, -2, 0, look.dp(3), 0, look.dp(8)));
        c1.addView(toggle("Включить самоконтроль", store.limitOn(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setLimitOn(v);
                Cloud.limitChanged();
                showTab(TAB_LIMIT);
            }
        }));
        col.addView(c1, lp(-1, -2, 0, 0, 0, look.dp(10)));

        LinearLayout c2 = card();
        c2.addView(label("Что считать", 13, look.text, true));
        c2.addView(segment(new String[]{"За день", "За заход"}, store.limitMode(), new Pick() {
            @Override
            public void pick(int i) {
                store.setLimitMode(i);
                Cloud.limitChanged();
                showTab(TAB_LIMIT);
            }
        }), lp(-1, -2, 0, look.dp(6), 0, look.dp(4)));
        c2.addView(label(store.limitMode() == Store.MODE_SESSION
                ? "Заход — это время подряд: перерыв дольше 5 минут начинает новый заход."
                : "Всё время в TikTok с полуночи.", 11.5f, look.sub, false));
        col.addView(c2, lp(-1, -2, 0, 0, 0, look.dp(10)));

        LinearLayout c3 = card();
        c3.addView(label("Лимит: " + Limit.duration(store.limitMinutes() * 60L), 13, look.text, true));
        final int[] presets = {30, 60, 90, 120, 180};
        String[] names = new String[presets.length];
        int sel = -1;
        for (int i = 0; i < presets.length; i++) {
            names[i] = presets[i] < 60 ? presets[i] + " м" : (presets[i] / 60) + " ч" + (presets[i] % 60 == 0 ? "" : " 30");
            if (presets[i] == store.limitMinutes()) sel = i;
        }
        c3.addView(segment(names, sel, new Pick() {
            @Override
            public void pick(int i) {
                store.setLimitMinutes(presets[i]);
                Cloud.limitChanged();
                showTab(TAB_LIMIT);
            }
        }), lp(-1, -2, 0, look.dp(6), 0, look.dp(6)));
        LinearLayout step = new LinearLayout(a);
        step.setOrientation(LinearLayout.HORIZONTAL);
        step.addView(button("− 5 мин", false, new Runnable() {
            @Override
            public void run() {
                store.setLimitMinutes(store.limitMinutes() - 5);
                Cloud.limitChanged();
                showTab(TAB_LIMIT);
            }
        }), new LinearLayout.LayoutParams(0, -2, 1f));
        step.addView(button("+ 5 мин", false, new Runnable() {
            @Override
            public void run() {
                store.setLimitMinutes(store.limitMinutes() + 5);
                Cloud.limitChanged();
                showTab(TAB_LIMIT);
            }
        }), lp(0, -2, look.dp(8), 0, 0, 0, 1f));
        c3.addView(step);
        col.addView(c3, lp(-1, -2, 0, 0, 0, look.dp(10)));

        LinearLayout c4 = card();
        c4.addView(label("Кнопка «Ещё»: напомнить через " + store.snoozeMinutes() + " мин", 13, look.text, true));
        final int[] snz = {5, 10, 15, 30};
        String[] sn = new String[snz.length];
        int ss = -1;
        for (int i = 0; i < snz.length; i++) {
            sn[i] = snz[i] + " м";
            if (snz[i] == store.snoozeMinutes()) ss = i;
        }
        c4.addView(segment(sn, ss, new Pick() {
            @Override
            public void pick(int i) {
                store.setSnoozeMinutes(snz[i]);
                showTab(TAB_LIMIT);
            }
        }), lp(-1, -2, 0, look.dp(6), 0, 0));
        col.addView(c4, lp(-1, -2, 0, 0, 0, look.dp(10)));

        col.addView(button("Показать облачко сейчас", true, new Runnable() {
            @Override
            public void run() {
                dismiss();
                Cloud.preview();
            }
        }), lp(-1, -2, 0, 0, 0, look.dp(8)));
        col.addView(label("Облачко не появляется, пока ты печатаешь. Его можно переждать кнопкой «Ещё».",
                11, look.sub, false), lp(-1, -2, look.dp(4), 0, look.dp(4), look.dp(8)));
        return col;
    }

    // ---- settings ------------------------------------------------------------------

    private View buildSettings() {
        LinearLayout col = column();

        LinearLayout ai = card();
        ai.addView(label("ИИ-помощник", 15, look.text, true));
        ai.addView(label(store.hasKey()
                ? "Ключ добавлен: " + store.keyMasked() + ". Вопросы из чата уходят выбранному сервису."
                : "Нужен твой ключ (платный доступ к ИИ). Без него помощник только подбирает запросы для поиска TikTok.",
                12.5f, look.sub, false), lp(-1, -2, 0, look.dp(3), 0, look.dp(8)));
        ai.addView(segment(new String[]{"Anthropic", "OpenAI-совместимый"}, store.provider(), new Pick() {
            @Override
            public void pick(int i) {
                store.setProvider(i);
                showTab(TAB_SETTINGS);
            }
        }), lp(-1, -2, 0, 0, 0, look.dp(8)));
        ai.addView(button(store.hasKey() ? "Заменить ключ" : "Добавить ключ", true, new Runnable() {
            @Override
            public void run() {
                askText("Ключ ИИ", "Вставь ключ. Он хранится только на телефоне и уходит только выбранному сервису.", "", true, new Text() {
                    @Override
                    public void got(String v) {
                        store.setKey(v);
                        showTab(TAB_SETTINGS);
                    }
                });
            }
        }));
        if (store.hasKey()) {
            ai.addView(button("Удалить ключ", false, new Runnable() {
                @Override
                public void run() {
                    store.setKey("");
                    showTab(TAB_SETTINGS);
                }
            }), lp(-1, -2, 0, look.dp(6), 0, 0));
        }
        ai.addView(button("Модель: " + store.model(), false, new Runnable() {
            @Override
            public void run() {
                askText("Название модели", "Пусто — модель по умолчанию.", store.hasCustomModel() ? store.model() : "", false, new Text() {
                    @Override
                    public void got(String v) {
                        store.setModel(v);
                        showTab(TAB_SETTINGS);
                    }
                });
            }
        }), lp(-1, -2, 0, look.dp(6), 0, 0));
        if (store.provider() == Store.AI_COMPAT) {
            ai.addView(button("Адрес: " + store.baseUrl(), false, new Runnable() {
                @Override
                public void run() {
                    askText("Адрес сервиса", "Начинается с https://. Пусто — адрес по умолчанию.", store.hasCustomBase() ? store.baseUrl() : "", false, new Text() {
                        @Override
                        public void got(String v) {
                            store.setBaseUrl(v);
                            showTab(TAB_SETTINGS);
                        }
                    });
                }
            }), lp(-1, -2, 0, look.dp(6), 0, 0));
        }
        ai.addView(toggle("Рассказывать ИИ про моё время в TikTok", store.sendStats(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setSendStats(v);
            }
        }), lp(-1, -2, 0, look.dp(8), 0, 0));
        ai.addView(button("Очистить чат", false, new Runnable() {
            @Override
            public void run() {
                CHAT.clear();
                toast("Чат очищен");
            }
        }), lp(-1, -2, 0, look.dp(6), 0, 0));
        col.addView(ai, lp(-1, -2, 0, 0, 0, look.dp(10)));

        LinearLayout cl = card();
        cl.addView(label("Облачко в настройках", 15, look.text, true));
        cl.addView(toggle("Показывать облачко в конце настроек", store.handleOn(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setHandleOn(v);
                Cloud.limitChanged();
            }
        }), lp(-1, -2, 0, look.dp(6), 0, 0));
        cl.addView(label("Если плагин не сможет встроить облачко в сам список, оно встанет плавающей кнопкой:", 11.5f, look.sub, false), lp(-1, -2, 0, look.dp(8), 0, look.dp(4)));
        cl.addView(segment(new String[]{"По центру", "Справа", "Слева"}, store.handlePos(), new Pick() {
            @Override
            public void pick(int i) {
                store.setHandlePos(i);
                showTab(TAB_SETTINGS);
            }
        }));
        col.addView(cl, lp(-1, -2, 0, 0, 0, look.dp(10)));

        LinearLayout lk = card();
        lk.addView(label("Вид", 15, look.text, true));
        lk.addView(label("Сейчас: " + look.styleName() + " (" + look.styleSource + "), цвет из: " + look.accentSource + ".", 11.5f, look.sub, false), lp(-1, -2, 0, look.dp(2), 0, look.dp(6)));
        lk.addView(label("Стиль", 12, look.sub, false));
        lk.addView(segment(new String[]{"Как в margy t", "Material", "Glass", "Fluent"}, store.style(), new Pick() {
            @Override
            public void pick(int i) {
                store.setStyle(i);
                rebuild();
            }
        }), lp(-1, -2, 0, look.dp(4), 0, look.dp(8)));
        lk.addView(label("Тема", 12, look.sub, false));
        lk.addView(segment(new String[]{"Авто", "Тёмная", "Светлая", "AMOLED"}, store.theme(), new Pick() {
            @Override
            public void pick(int i) {
                store.setTheme(i);
                rebuild();
            }
        }), lp(-1, -2, 0, look.dp(4), 0, look.dp(8)));
        lk.addView(label("Цвет", 12, look.sub, false));
        lk.addView(swatches(), lp(-1, -2, 0, look.dp(4), 0, look.dp(8)));
        lk.addView(label("Скругление", 12, look.sub, false));
        lk.addView(segment(new String[]{"Малое", "Среднее", "Большое"}, store.round(), new Pick() {
            @Override
            public void pick(int i) {
                store.setRound(i);
                rebuild();
            }
        }), lp(-1, -2, 0, look.dp(4), 0, look.dp(8)));
        lk.addView(label("Размер текста", 12, look.sub, false));
        lk.addView(segment(new String[]{"Мелкий", "Обычный", "Крупный"}, store.textSize(), new Pick() {
            @Override
            public void pick(int i) {
                store.setTextSize(i);
                rebuild();
            }
        }), lp(-1, -2, 0, look.dp(4), 0, 0));
        col.addView(lk, lp(-1, -2, 0, 0, 0, look.dp(10)));

        LinearLayout more = card();
        more.addView(label("Данные", 15, look.text, true));
        more.addView(button("Скопировать отчёт для автора", false, new Runnable() {
            @Override
            public void run() {
                copyReport();
            }
        }), lp(-1, -2, 0, look.dp(6), 0, 0));
        more.addView(button("Стереть статистику времени", false, new Runnable() {
            @Override
            public void run() {
                confirm("Стереть статистику?", "Числа о времени в TikTok пропадут. Настройки и ключ останутся.", new Runnable() {
                    @Override
                    public void run() {
                        Cloud.clearUsage();
                        showTab(TAB_SETTINGS);
                    }
                });
            }
        }), lp(-1, -2, 0, look.dp(6), 0, 0));
        more.addView(button("Сбросить настройки", false, new Runnable() {
            @Override
            public void run() {
                confirm("Сбросить настройки?", "Вид, лимит и облачко вернутся к стандартным. Ключ ИИ и статистика останутся.", new Runnable() {
                    @Override
                    public void run() {
                        store.resetSettings();
                        Cloud.limitChanged();
                        rebuild();
                    }
                });
            }
        }), lp(-1, -2, 0, look.dp(6), 0, 0));
        col.addView(more, lp(-1, -2, 0, 0, 0, look.dp(10)));

        col.addView(label("Облако " + Cloud.VERSION + " · другие плагины mewrm: SafeNet, Creator Kit", 11, look.sub, false), lp(-1, -2, look.dp(4), 0, look.dp(4), look.dp(8)));
        return col;
    }

    /** The look changed: draw the window again in it. */
    private void rebuild() {
        try {
            look = new Look(a, store);
            ViewGroup holder = (ViewGroup) (body == null ? null : body.getParent() == null ? null : body.getParent().getParent());
            if (dialog == null || holder == null) return;
            int t = tab;
            holder.removeAllViews();
            holder.addView(buildRoot(), new FrameLayout.LayoutParams(-1, -1));
            showTab(t);
            styleWindow();
        } catch (Throwable t) {
            Cloud.fail("rebuild", t);
        }
    }

    private void copyReport() {
        try {
            long now = System.currentTimeMillis();
            StringBuilder sb = new StringBuilder();
            sb.append("Облако ").append(Cloud.VERSION).append('\n');
            sb.append("Android ").append(Build.VERSION.SDK_INT).append(", ").append(Build.MODEL).append('\n');
            sb.append("Вид: ").append(look.styleName()).append(" (").append(look.styleSource).append(")\n");
            sb.append("Самоконтроль: ").append(store.limitOn() ? "включён, " + store.limitMinutes() + " мин, " + (store.limitMode() == Store.MODE_SESSION ? "за заход" : "за день") : "выключен").append('\n');
            sb.append("ИИ: ").append(store.hasKey() ? "ключ есть" : "ключа нет").append(", ").append(store.provider() == Store.AI_COMPAT ? "OpenAI-совместимый" : "Anthropic").append(", модель ").append(store.model()).append('\n');
            sb.append("Сегодня: ").append(Limit.duration(usage.todaySec(now))).append('\n');
            sb.append("Облегчённый режим: ").append(Bridge.lite() ? "да" : "нет").append('\n');
            sb.append(Cloud.diag());
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Cloud", sb.toString()));
            toast("Отчёт скопирован. Ключ в него не входит.");
        } catch (Throwable t) {
            Cloud.fail("report", t);
        }
    }

    // ---- small view helpers --------------------------------------------------------

    private interface Flag {
        void set(boolean v);
    }

    private interface Pick {
        void pick(int i);
    }

    private interface Text {
        void got(String v);
    }

    private LinearLayout column() {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(0, 0, 0, look.dp(8));
        return c;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(look.dp(14), look.dp(12), look.dp(14), look.dp(12));
        c.setBackground(look.box(look.card, look.rCard, look.outline != 0));
        return c;
    }

    private TextView label(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * look.textScale);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private TextView button(String s, boolean filled, final Runnable r) {
        TextView t = label(s, 14, filled ? look.onAccent : look.text, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(look.dp(14), look.dp(10), look.dp(14), look.dp(10));
        t.setBackground(filled ? look.box(look.accent, look.rButton, false) : look.box(look.chip, look.rButton, true));
        t.setClickable(true);
        t.setContentDescription(s);
        t.setOnClickListener(Cloud.click(r));
        return t;
    }

    private View toggle(String name, boolean on, final Flag f) {
        final boolean[] state = {on};
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        TextView n = label(name, 14, look.text, false);
        row.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView sw = label(on ? "ВКЛ" : "ВЫКЛ", 12, on ? look.onAccent : look.sub, true);
        sw.setGravity(Gravity.CENTER);
        sw.setPadding(look.dp(14), look.dp(7), look.dp(14), look.dp(7));
        sw.setBackground(on ? look.box(look.accent, look.rChip, false) : look.box(look.chip, look.rChip, true));
        row.addView(sw);
        row.setOnClickListener(Cloud.click(new Runnable() {
            @Override
            public void run() {
                state[0] = !state[0];
                sw.setText(state[0] ? "ВКЛ" : "ВЫКЛ");
                sw.setTextColor(state[0] ? look.onAccent : look.sub);
                sw.setBackground(state[0] ? look.box(look.accent, look.rChip, false) : look.box(look.chip, look.rChip, true));
                f.set(state[0]);
            }
        }));
        return row;
    }

    private View segment(String[] names, int selected, final Pick p) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            boolean on = i == selected;
            TextView t = label(names[i], 12.5f, on ? look.onAccent : look.text, on);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setPadding(look.dp(4), look.dp(9), look.dp(4), look.dp(9));
            t.setBackground(on ? look.box(look.accent, look.rChip, false) : look.box(look.chip, look.rChip, true));
            t.setClickable(true);
            t.setOnClickListener(Cloud.click(new Runnable() {
                @Override
                public void run() {
                    p.pick(idx);
                }
            }));
            row.addView(t, lp(0, -2, i == 0 ? 0 : look.dp(5), 0, 0, 0, 1f));
        }
        return row;
    }

    private View swatches() {
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView auto = label("Авто", 12, store.accent() == 0 ? look.onAccent : look.text, true);
        auto.setGravity(Gravity.CENTER);
        auto.setPadding(look.dp(12), 0, look.dp(12), 0);
        auto.setBackground(store.accent() == 0 ? look.box(look.accent, look.rChip, false) : look.box(look.chip, look.rChip, true));
        auto.setClickable(true);
        auto.setOnClickListener(Cloud.click(new Runnable() {
            @Override
            public void run() {
                store.setAccent(0);
                rebuild();
            }
        }));
        row.addView(auto, lp(-2, look.dp(36), 0, 0, look.dp(8), 0));
        for (int i = 0; i < SWATCHES.length; i++) {
            final int color = SWATCHES[i];
            View s = new View(a);
            boolean on = store.accent() == color;
            s.setBackground(look.circle(color, on ? look.text : 0, on ? look.dp(3) : 0));
            s.setClickable(true);
            s.setContentDescription("Цвет " + (i + 1));
            s.setOnClickListener(Cloud.click(new Runnable() {
                @Override
                public void run() {
                    store.setAccent(color);
                    rebuild();
                }
            }));
            row.addView(s, lp(look.dp(36), look.dp(36), 0, 0, look.dp(8), 0));
        }
        hs.addView(row);
        return hs;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(l, t, r, b);
        return p;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b, float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
        p.setMargins(l, t, r, b);
        return p;
    }

    private void toast(String s) {
        try {
            Toast.makeText(a, s, Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Cloud.fail("toast", t);
        }
    }

    private void askText(String title, String hint, String current, boolean secret, final Text done) {
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(look.dp(18), look.dp(16), look.dp(18), look.dp(14));
        col.addView(label(title, 16, look.text, true));
        col.addView(label(hint, 12.5f, look.sub, false), lp(-1, -2, 0, look.dp(4), 0, look.dp(10)));
        final EditText e = new EditText(a);
        e.setText(current);
        e.setTextColor(look.text);
        e.setSingleLine(true);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_VARIATION_URI));
        if (secret) e.setTransformationMethod(PasswordTransformationMethod.getInstance());
        e.setPadding(look.dp(12), look.dp(10), look.dp(12), look.dp(10));
        e.setBackground(look.box(look.chip, look.rButton, true));
        col.addView(e, lp(-1, -2, 0, 0, 0, look.dp(12)));
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(button("Отмена", false, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
            }
        }), new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(button("Сохранить", true, new Runnable() {
            @Override
            public void run() {
                String v = e.getText().toString().trim();
                d.dismiss();
                done.got(v);
            }
        }), lp(0, -2, look.dp(8), 0, 0, 0, 1f));
        col.addView(row);
        d.setContentView(col);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(look.dialogBg());
            w.setLayout(Math.min(a.getResources().getDisplayMetrics().widthPixels - look.dp(32), look.dp(420)), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.show();
    }

    private void confirm(String title, String text, final Runnable yes) {
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(look.dp(18), look.dp(16), look.dp(18), look.dp(14));
        col.addView(label(title, 16, look.text, true));
        col.addView(label(text, 13, look.sub, false), lp(-1, -2, 0, look.dp(4), 0, look.dp(12)));
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(button("Отмена", false, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
            }
        }), new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(button("Да", true, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
                yes.run();
            }
        }), lp(0, -2, look.dp(8), 0, 0, 0, 1f));
        col.addView(row);
        d.setContentView(col);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(look.dialogBg());
            w.setLayout(Math.min(a.getResources().getDisplayMetrics().widthPixels - look.dp(32), look.dp(400)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        d.show();
    }
}
