package cat.mewrm.cloud;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Helps with the TikTok search: turns a question into a few short queries without any AI (the offline helper), and opens the
 * search in TikTok, or copies the query when this version of the app does not take the link.
 */
final class Search {
    private Search() {}

    private static final String[][] TOPICS = {
        {"уснуть|сон|бессонниц|засып|не сплю|спать", "как быстро уснуть|расслабляющая музыка для сна|дыхание 4-7-8 для сна"},
        {"готов|приготов|рецепт|ужин|обед|завтрак|поесть|вкусн", "простой рецепт на ужин|быстрый ужин за 15 минут|что приготовить из того что есть"},
        {"спорт|трениров|зарядк|похуде|пресс|растяжк", "зарядка на 10 минут|тренировка дома без инвентаря|растяжка перед сном"},
        {"учёб|учеб|экзамен|урок|запомн|концентр|сосредоточ", "как сосредоточиться на учёбе|техника помодоро|как быстро запоминать"},
        {"тревог|стресс|нервнич|успокоит|волну", "как успокоиться за минуту|дыхательная гимнастика от стресса|медитация 5 минут"},
        {"скучно|чем заняться|делать нечего|заняться", "чем заняться дома|идеи на вечер|что сделать за 10 минут"},
        {"мотивац|лень|не хочу|вдохнов", "мотивация на день|как перестать лениться|правило пяти секунд"},
        {"уборк|порядок|убрат|стирк", "быстрая уборка за 15 минут|лайфхаки для уборки|как держать порядок"},
        {"фильм|сериал|посмотреть", "что посмотреть вечером|подборка фильмов|лучшие сериалы"},
        {"английск|язык|слов", "английский для начинающих|как учить слова|разговорный английский"},
        {"музык|гитар|пианин|петь|вокал", "уроки гитары для начинающих|как научиться петь|простые песни на пианино"},
        {"рисова|нарисов|скетч", "как научиться рисовать|рисунки для начинающих|скетчинг для новичков"},
        {"монтаж|видео|снимать|ролик", "монтаж видео на телефоне|как снимать красивые видео|идеи для видео"},
    };

    /** Up to three short queries for a question, without AI. Topic words give ready queries, the rest comes from the question itself. */
    static List<String> offline(String question) {
        List<String> out = new ArrayList<String>();
        if (question == null) return out;
        String q = question.trim().toLowerCase(Locale.ROOT);
        if (q.length() == 0) return out;
        for (int i = 0; i < TOPICS.length && out.size() < 3; i++) {
            String[] words = TOPICS[i][0].split("\\|");
            boolean hit = false;
            for (int w = 0; w < words.length; w++) {
                if (q.contains(words[w])) {
                    hit = true;
                    break;
                }
            }
            if (!hit) continue;
            String[] ready = TOPICS[i][1].split("\\|");
            for (int r = 0; r < ready.length && out.size() < 3; r++) add(out, ready[r]);
        }
        if (out.size() < 3) add(out, clean(q));
        return out;
    }

    /** The question without question marks, greetings and filler, at most eight words. */
    static String clean(String q) {
        String s = q.toLowerCase(Locale.ROOT).replaceAll("[?!.,;:\"«»()]+", " ").replaceAll("\\s+", " ").trim();
        String[] stop = {"пожалуйста ", "помоги мне ", "помоги ", "подскажи ", "расскажи ", "скажи ", "привет ", "хочу ", "как мне ", "мне нужно "};
        boolean again = true;
        while (again) {
            again = false;
            for (int i = 0; i < stop.length; i++) {
                if (s.startsWith(stop[i])) {
                    s = s.substring(stop[i].length());
                    again = true;
                }
            }
        }
        String[] words = s.split(" ");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < words.length && i < 8; i++) {
            if (i > 0) sb.append(' ');
            sb.append(words[i]);
        }
        return sb.toString().trim();
    }

    private static void add(List<String> out, String q) {
        if (q == null) return;
        String t = q.trim();
        if (t.length() < 2) return;
        for (int i = 0; i < out.size(); i++) {
            if (out.get(i).equalsIgnoreCase(t)) return;
        }
        out.add(t);
    }

    static String link(String query) {
        try {
            return "https://www.tiktok.com/search?q=" + URLEncoder.encode(query, "UTF-8");
        } catch (Throwable t) {
            return "https://www.tiktok.com/search";
        }
    }

    /** Opens the query in the TikTok search. If nothing takes the link, copies the query so it can be pasted into the search field. */
    static void open(Activity a, String query) {
        if (a == null || query == null) return;
        try {
            Intent in = new Intent(Intent.ACTION_VIEW, Uri.parse(link(query)));
            in.setPackage(a.getPackageName());
            a.startActivity(in);
            return;
        } catch (Throwable first) {
            // this build of the app does not take the link: try without a package, then copy
        }
        try {
            Intent in = new Intent(Intent.ACTION_VIEW, Uri.parse(link(query)));
            a.startActivity(in);
            return;
        } catch (Throwable second) {
            // fall through to copy
        }
        copy(a, query, "Не получилось открыть поиск. Запрос скопирован: вставь его в поиск TikTok.");
    }

    static void copy(Context c, String query, String message) {
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("TikTok", query));
            Toast.makeText(c, message, Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            Cloud.fail("copy", t);
        }
    }
}
