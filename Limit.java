package cat.mewrm.cloud;

/**
 * When to show the self-control cloud. No Android in here. Off unless the person switched it on.
 * After "a bit more" the next reminder comes after the chosen number of minutes.
 */
final class Limit {
    private long snoozeUntil;
    private int shown;

    /** True when the cloud should be shown now. */
    boolean due(boolean on, int mode, int limitMinutes, long daySec, long sessionSec, long now) {
        if (!on) return false;
        if (now < snoozeUntil) return false;
        long used = mode == Store.MODE_SESSION ? sessionSec : daySec;
        return used >= limitMinutes * 60L;
    }

    void snooze(long now, int minutes) {
        snoozeUntil = now + minutes * 60_000L;
    }

    /** The cloud has been shown (counted for the wording of the next one). */
    void noteShown() {
        shown++;
    }

    int shownCount() {
        return shown;
    }

    void reset() {
        snoozeUntil = 0;
        shown = 0;
    }

    /** "45 мин" / "1 ч 05 мин" / "2 ч". */
    static String duration(long sec) {
        long min = Math.max(0, sec) / 60;
        if (min < 60) return min + " мин";
        long h = min / 60;
        long m = min % 60;
        return m == 0 ? h + " ч" : h + " ч " + (m < 10 ? "0" : "") + m + " мин";
    }

    /** Shorter for the little cloud: "45м" / "1ч 05м". */
    static String shortDuration(long sec) {
        long min = Math.max(0, sec) / 60;
        if (min < 60) return min + "м";
        long h = min / 60;
        long m = min % 60;
        return h + "ч " + (m < 10 ? "0" : "") + m + "м";
    }

    /** What the cloud says. over = minutes beyond the limit. */
    static String message(int mode, long usedSec, int limitMinutes, int shown) {
        String used = duration(usedSec);
        String limit = duration(limitMinutes * 60L);
        long over = Math.max(0, usedSec / 60 - limitMinutes);
        String head;
        if (mode == Store.MODE_SESSION) head = "Ты в ленте уже " + used + " подряд";
        else head = "Сегодня в TikTok уже " + used;
        String tail;
        if (shown <= 0 || over < 10) tail = "Твой лимит: " + limit + ". Сделаем паузу?";
        else if (over < 30) tail = "Лимит " + limit + " прошёл " + over + " мин назад. Может, перерыв?";
        else tail = "Это уже на " + duration(over * 60) + " больше лимита. Давай закончим?";
        return head + ". " + tail;
    }
}
