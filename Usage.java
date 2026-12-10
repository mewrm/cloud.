package cat.mewrm.cloud;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/**
 * Counts how long the app was on screen. No Android in here, so it can be tested on a computer.
 *
 * Time is counted between resume() and pause(); flush() adds what has passed so far (the plugin calls it from a timer, so a crash
 * loses a minute or two at most). Each day keeps: seconds, how many times the app was opened, the longest stretch without a break,
 * and seconds per hour. A "stretch" goes on when the break was shorter than five minutes.
 */
final class Usage {
    interface Sink {
        String get(String dayKey);
        void put(String dayKey, String value);
        void prune(String keepFromKey);
    }

    static final class Day {
        final String key;
        long sec;
        int opens;
        long maxSession;
        final long[] hours = new long[24];

        Day(String key) {
            this.key = key;
        }

        String encode() {
            StringBuilder sb = new StringBuilder();
            sb.append(sec).append(';').append(opens).append(';').append(maxSession).append(';');
            for (int i = 0; i < 24; i++) {
                if (i > 0) sb.append(',');
                sb.append(hours[i]);
            }
            return sb.toString();
        }

        static Day decode(String key, String s) {
            Day d = new Day(key);
            if (s == null) return d;
            try {
                String[] p = s.split(";", -1);
                if (p.length < 4) return d;
                d.sec = Math.max(0, Long.parseLong(p[0]));
                d.opens = (int) Math.max(0, Long.parseLong(p[1]));
                d.maxSession = Math.max(0, Long.parseLong(p[2]));
                String[] h = p[3].split(",", -1);
                for (int i = 0; i < 24 && i < h.length; i++) d.hours[i] = Math.max(0, Long.parseLong(h[i]));
            } catch (NumberFormatException e) {
                return new Day(key);
            }
            return d;
        }
    }

    static final long BREAK_MS = 5L * 60L * 1000L;
    static final long MAX_STEP_MS = 15L * 60L * 1000L;
    static final int KEEP_DAYS = 35;

    private final Sink sink;
    private final TimeZone tz;
    private final Map<String, Day> days = new HashMap<String, Day>();

    private boolean running;
    private long mark;
    private long lastPause = Long.MIN_VALUE;
    private long sessionSec;
    private long sessionFrac;   // milliseconds that do not make a whole second yet
    private boolean pruned;

    Usage(Sink sink, TimeZone tz) {
        this.sink = sink;
        this.tz = tz == null ? TimeZone.getDefault() : tz;
    }

    // ---- days -------------------------------------------------------------------

    String key(long ms) {
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(ms);
        int y = c.get(Calendar.YEAR);
        int m = c.get(Calendar.MONTH) + 1;
        int d = c.get(Calendar.DAY_OF_MONTH);
        return String.format(java.util.Locale.ROOT, "%04d%02d%02d", y, m, d);
    }

    Day day(String key) {
        Day d = days.get(key);
        if (d == null) {
            d = Day.decode(key, sink.get(key));
            days.put(key, d);
        }
        return d;
    }

    /** The last n days, oldest first, ending with the day of "now". */
    List<Day> lastDays(long now, int n) {
        List<Day> out = new ArrayList<Day>();
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(now);
        c.add(Calendar.DAY_OF_MONTH, -(n - 1));
        for (int i = 0; i < n; i++) {
            out.add(day(key(c.getTimeInMillis())));
            c.add(Calendar.DAY_OF_MONTH, 1);
        }
        return out;
    }

    /** Weekday of a day key, Calendar.MONDAY .. Calendar.SUNDAY. */
    int weekday(String key) {
        Calendar c = Calendar.getInstance(tz);
        c.clear();
        c.set(Integer.parseInt(key.substring(0, 4)), Integer.parseInt(key.substring(4, 6)) - 1, Integer.parseInt(key.substring(6, 8)));
        return c.get(Calendar.DAY_OF_WEEK);
    }

    // ---- counting ---------------------------------------------------------------

    void resume(long now) {
        if (running) {
            flush(now);
            return;
        }
        if (lastPause == Long.MIN_VALUE || now - lastPause > BREAK_MS || now < lastPause) {
            sessionSec = 0;
            sessionFrac = 0;
            Day d = day(key(now));
            d.opens++;
            save(d);
        }
        running = true;
        mark = now;
    }

    void pause(long now) {
        if (!running) return;
        flush(now);
        running = false;
        lastPause = now;
    }

    boolean isRunning() {
        return running;
    }

    /** Adds the time since the last call. Safe to call as often as wanted. */
    void flush(long now) {
        if (!running) return;
        long from = mark;
        if (now < from) {
            mark = now;
            return;
        }
        long to = Math.min(now, from + MAX_STEP_MS);
        mark = now;
        addSpan(from, to);
    }

    /** Splits the span at hour borders (and so at midnight) and adds each piece to its day and hour. */
    private void addSpan(long from, long to) {
        Calendar c = Calendar.getInstance(tz);
        long cur = from;
        int guard = 0;
        Day last = null;
        while (cur < to && guard++ < 40) {
            c.setTimeInMillis(cur);
            int hour = c.get(Calendar.HOUR_OF_DAY);
            c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            c.add(Calendar.HOUR_OF_DAY, 1);
            long end = Math.min(to, c.getTimeInMillis());
            long ms = end - cur;
            Day d = day(key(cur));
            long total = ms + fracOf(d);
            long secs = total / 1000L;
            setFrac(d, total % 1000L);
            d.sec += secs;
            d.hours[hour] += secs;
            sessionSec += secs;
            if (sessionSec > d.maxSession) d.maxSession = sessionSec;
            last = d;
            cur = end;
        }
        if (last != null) {
            save(last);
        }
    }

    // milliseconds that did not make a second yet are carried in memory only
    private final Map<String, Long> carry = new HashMap<String, Long>();

    private long fracOf(Day d) {
        Long v = carry.get(d.key);
        return v == null ? 0L : v;
    }

    private void setFrac(Day d, long v) {
        carry.put(d.key, v);
    }

    private void save(Day d) {
        try {
            sink.put(d.key, d.encode());
            if (!pruned) {
                pruned = true;
                Calendar c = Calendar.getInstance(tz);
                c.add(Calendar.DAY_OF_MONTH, -KEEP_DAYS);
                sink.prune(key(c.getTimeInMillis()));
            }
        } catch (Throwable t) {
            // the numbers stay in memory
        }
    }

    // ---- questions ----------------------------------------------------------------

    /** Seconds today, including the time that has not been flushed yet. */
    long todaySec(long now) {
        flush(now);
        return day(key(now)).sec;
    }

    long sessionSec(long now) {
        flush(now);
        return sessionSec;
    }

    /** Average seconds per day over the days that had any use, among the last n days. */
    long averageSec(long now, int n) {
        flush(now);
        long sum = 0;
        int used = 0;
        List<Day> list = lastDays(now, n);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).sec > 0) {
                sum += list.get(i).sec;
                used++;
            }
        }
        return used == 0 ? 0 : sum / used;
    }

    /**
     * How many days in a row, up to and including today, stayed within the limit. Days before the first recorded use are not counted
     * (otherwise the first day would show a streak of 28). A day with no use after that counts as within the limit.
     */
    int streakWithin(long now, int limitMinutes, int maxDays) {
        flush(now);
        long limit = limitMinutes * 60L;
        List<Day> list = lastDays(now, maxDays);
        int first = -1;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).sec > 0 || list.get(i).opens > 0) {
                first = i;
                break;
            }
        }
        if (first < 0) return 0;
        int n = 0;
        for (int i = list.size() - 1; i >= first; i--) {
            if (list.get(i).sec <= limit) n++;
            else break;
        }
        return n;
    }

    /** The hour (0-23) with most use over the last n days, or -1 if there is no use. */
    int peakHour(long now, int n) {
        flush(now);
        long[] sum = new long[24];
        List<Day> list = lastDays(now, n);
        for (int i = 0; i < list.size(); i++) {
            for (int h = 0; h < 24; h++) sum[h] += list.get(i).hours[h];
        }
        int best = -1;
        long top = 0;
        for (int h = 0; h < 24; h++) {
            if (sum[h] > top) {
                top = sum[h];
                best = h;
            }
        }
        return best;
    }

    long[] hoursSum(long now, int n) {
        flush(now);
        long[] sum = new long[24];
        List<Day> list = lastDays(now, n);
        for (int i = 0; i < list.size(); i++) {
            for (int h = 0; h < 24; h++) sum[h] += list.get(i).hours[h];
        }
        return sum;
    }
}
