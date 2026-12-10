package cat.mewrm.cloud;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The assistant's connection to an AI service, with the person's own key: Anthropic's API, or any service that speaks the
 * OpenAI chat format. Nothing is sent without a key, nothing is sent except the chat text and (only if the person allowed it)
 * a short line of use-time numbers. The key is never written to the log, to the shared board or anywhere else.
 *
 * The reply may end with lines "ПОИСК: ..." (the system prompt asks for them); they become buttons that open TikTok search.
 */
final class Ai {
    private Ai() {}

    static final class Msg {
        final boolean user;
        final String text;

        Msg(boolean user, String text) {
            this.user = user;
            this.text = text;
        }
    }

    interface Done {
        void ok(String text);
        void fail(String why);
    }

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile boolean busy;

    private static final int MAX_REPLY_BYTES = 200 * 1024;
    private static final int MAX_HISTORY = 12;

    static boolean busy() {
        return busy;
    }

    // ---- the prompt ---------------------------------------------------------------

    static String system(String nowText, String statsLine) {
        StringBuilder sb = new StringBuilder();
        sb.append("Ты помощник «Облако» внутри TikTok-мода margy t. Отвечай на языке пользователя, по-дружески и коротко: ")
                .append("от трёх до восьми предложений или короткий список шагов, без воды. ")
                .append("В самом конце ответа ВСЕГДА добавь от одной до трёх отдельных строк вида «ПОИСК: <запрос>» ")
                .append("с короткими поисковыми запросами, которые человек вставит в поиск TikTok, чтобы найти подходящие видео по теме. ")
                .append("Не выдумывай ссылки, названия видео и имена авторов. ")
                .append("Если вопрос о здоровье, давай общие советы и упомяни врача, если симптомы серьёзные или не проходят. ")
                .append("Не помогай с опасным и вредным. ");
        if (nowText != null && nowText.length() > 0) sb.append("Сейчас у человека: ").append(nowText).append(". ");
        if (statsLine != null && statsLine.length() > 0) sb.append("Его статистика в TikTok: ").append(statsLine).append(". ");
        return sb.toString();
    }

    /**
     * The conversation as the services want it: starts with a user message, roles alternate (neighbours of the same kind are
     * joined), only the last few messages are kept.
     */
    static List<Msg> tidy(List<Msg> in) {
        List<Msg> out = new ArrayList<Msg>();
        for (int i = 0; i < in.size(); i++) {
            Msg m = in.get(i);
            if (m.text == null || m.text.trim().length() == 0) continue;
            if (out.isEmpty() && !m.user) continue;
            if (!out.isEmpty() && out.get(out.size() - 1).user == m.user) {
                Msg prev = out.remove(out.size() - 1);
                out.add(new Msg(m.user, prev.text + "\n" + m.text));
            } else {
                out.add(m);
            }
        }
        while (out.size() > MAX_HISTORY) out.remove(0);
        while (!out.isEmpty() && !out.get(0).user) out.remove(0);
        return out;
    }

    static String anthropicBody(String model, String system, List<Msg> history) throws Exception {
        JSONObject o = new JSONObject();
        o.put("model", model);
        o.put("max_tokens", 700);
        o.put("system", system);
        JSONArray arr = new JSONArray();
        List<Msg> h = tidy(history);
        for (int i = 0; i < h.size(); i++) {
            JSONObject m = new JSONObject();
            m.put("role", h.get(i).user ? "user" : "assistant");
            m.put("content", h.get(i).text);
            arr.put(m);
        }
        o.put("messages", arr);
        return o.toString();
    }

    static String compatBody(String model, String system, List<Msg> history) throws Exception {
        JSONObject o = new JSONObject();
        o.put("model", model);
        o.put("max_tokens", 700);
        JSONArray arr = new JSONArray();
        JSONObject sys = new JSONObject();
        sys.put("role", "system");
        sys.put("content", system);
        arr.put(sys);
        List<Msg> h = tidy(history);
        for (int i = 0; i < h.size(); i++) {
            JSONObject m = new JSONObject();
            m.put("role", h.get(i).user ? "user" : "assistant");
            m.put("content", h.get(i).text);
            arr.put(m);
        }
        o.put("messages", arr);
        return o.toString();
    }

    /** The text of a reply from Anthropic ("content": [{"type":"text","text":...}]), or null. */
    static String parseAnthropic(String json) {
        try {
            JSONObject o = new JSONObject(json);
            JSONArray c = o.optJSONArray("content");
            if (c == null) return null;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < c.length(); i++) {
                JSONObject part = c.optJSONObject(i);
                if (part != null && "text".equals(part.optString("type", "text"))) sb.append(part.optString("text", ""));
            }
            String s = sb.toString().trim();
            return s.length() == 0 ? null : s;
        } catch (Throwable t) {
            return null;
        }
    }

    /** The text of a reply in the OpenAI chat format, or null. */
    static String parseCompat(String json) {
        try {
            JSONObject o = new JSONObject(json);
            JSONArray ch = o.optJSONArray("choices");
            if (ch == null || ch.length() == 0) return null;
            JSONObject msg = ch.getJSONObject(0).optJSONObject("message");
            if (msg == null) return null;
            String s = msg.optString("content", "").trim();
            return s.length() == 0 ? null : s;
        } catch (Throwable t) {
            return null;
        }
    }

    /** The service's own message from an error reply, shortened. */
    static String errorMessage(String json) {
        try {
            JSONObject o = new JSONObject(json);
            Object e = o.opt("error");
            if (e instanceof JSONObject) {
                String m = ((JSONObject) e).optString("message", "");
                if (m.length() > 0) return cut(m, 160);
            } else if (e instanceof String) {
                return cut((String) e, 160);
            }
        } catch (Throwable t) {
            // not json
        }
        return "";
    }

    static String friendly(int code, String serviceMessage) {
        String extra = serviceMessage.length() > 0 ? " (" + serviceMessage + ")" : "";
        if (code == 401 || code == 403) return "Сервис не принял ключ. Проверь его в настройках помощника." + extra;
        if (code == 402) return "На ключе закончились деньги или не включена оплата." + extra;
        if (code == 404) return "Сервис не нашёл модель или адрес. Проверь название модели и адрес в настройках." + extra;
        if (code == 429) return "Слишком много запросов или закончился лимит на ключе. Подожди немного." + extra;
        if (code == 400) return "Сервис не принял запрос." + extra;
        if (code >= 500) return "Сервис ИИ сейчас недоступен. Попробуй позже.";
        return "Сервис ответил ошибкой " + code + "." + extra;
    }

    private static String cut(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    // ---- search lines ---------------------------------------------------------------

    private static final Pattern SEARCH = Pattern.compile(
            "^[\\s>*_`\\-•]*(?:поиск|search)[*_`]*\\s*[:：]\\s*[*_`\"«“]*(.+?)[*_`\"»”]*\\s*$",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE | Pattern.UNICODE_CASE);

    /** The "ПОИСК: ..." queries of a reply, at most three, without duplicates. */
    static List<String> searches(String reply) {
        List<String> out = new ArrayList<String>();
        if (reply == null) return out;
        Matcher m = SEARCH.matcher(reply);
        while (m.find() && out.size() < 3) {
            String q = m.group(1).trim();
            if (q.length() < 2 || q.length() > 80) continue;
            boolean dup = false;
            for (int i = 0; i < out.size(); i++) {
                if (out.get(i).equalsIgnoreCase(q)) dup = true;
            }
            if (!dup) out.add(q);
        }
        return out;
    }

    /** The reply without its "ПОИСК: ..." lines. */
    static String withoutSearches(String reply) {
        if (reply == null) return "";
        String s = SEARCH.matcher(reply).replaceAll("");
        s = s.replaceAll("\\n{3,}", "\n\n");
        return s.trim();
    }

    // ---- the request ---------------------------------------------------------------

    /**
     * Sends the conversation. Runs on a background thread; the answer comes back on the main thread. Only one question at a time.
     */
    static void ask(final Store store, final List<Msg> history, final String nowText, final String statsLine, final Done done) {
        if (busy) {
            done.fail("Подожди, прошлый вопрос ещё обрабатывается.");
            return;
        }
        if (!store.hasKey()) {
            done.fail("Нужен ключ ИИ. Добавь его в настройках помощника.");
            return;
        }
        busy = true;
        final String key = store.key();
        final int provider = store.provider();
        final String model = store.model();
        final String base = store.baseUrl();
        final List<Msg> copy = new ArrayList<Msg>(history);
        final String system = system(nowText, statsLine);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                String ok = null;
                String bad = null;
                HttpURLConnection c = null;
                try {
                    String body;
                    String url;
                    if (provider == Store.AI_COMPAT) {
                        body = compatBody(model, system, copy);
                        url = trimSlash(base) + "/chat/completions";
                    } else {
                        body = anthropicBody(model, system, copy);
                        url = trimSlash(base) + "/v1/messages";
                    }
                    if (!url.startsWith("https://")) {
                        bad = "Адрес сервиса должен начинаться с https://";
                    } else {
                        c = (HttpURLConnection) new URL(url).openConnection();
                        c.setConnectTimeout(15000);
                        c.setReadTimeout(45000);
                        c.setRequestMethod("POST");
                        c.setDoOutput(true);
                        c.setRequestProperty("Content-Type", "application/json");
                        if (provider == Store.AI_COMPAT) {
                            c.setRequestProperty("Authorization", "Bearer " + key);
                        } else {
                            c.setRequestProperty("x-api-key", key);
                            c.setRequestProperty("anthropic-version", "2023-06-01");
                        }
                        byte[] payload = body.getBytes(Charset.forName("UTF-8"));
                        OutputStream os = c.getOutputStream();
                        os.write(payload);
                        os.flush();
                        os.close();
                        int code = c.getResponseCode();
                        String text = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
                        if (code >= 200 && code < 300) {
                            String r = provider == Store.AI_COMPAT ? parseCompat(text) : parseAnthropic(text);
                            if (r == null) bad = "Сервис прислал ответ, который я не смог прочитать.";
                            else ok = r;
                        } else {
                            bad = friendly(code, errorMessage(text));
                        }
                    }
                } catch (java.net.UnknownHostException e) {
                    bad = "Нет связи с сервисом. Проверь интернет.";
                } catch (java.net.SocketTimeoutException e) {
                    bad = "Сервис долго не отвечает. Попробуй ещё раз.";
                } catch (Throwable t) {
                    bad = "Не получилось связаться с сервисом (" + t.getClass().getSimpleName() + ").";
                    Cloud.fail("ai", t);
                } finally {
                    if (c != null) {
                        try {
                            c.disconnect();
                        } catch (Throwable ignored) {
                            // closing is best effort
                        }
                    }
                    busy = false;
                }
                final String fok = ok;
                final String fbad = bad;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            if (fok != null) done.ok(fok);
                            else done.fail(fbad == null ? "Не получилось получить ответ." : fbad);
                        } catch (Throwable t) {
                            Cloud.fail("ai.done", t);
                        }
                    }
                });
            }
        });
    }

    private static String trimSlash(String s) {
        String r = s.trim();
        while (r.endsWith("/")) r = r.substring(0, r.length() - 1);
        return r;
    }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        int total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > MAX_REPLY_BYTES) break;
            out.write(buf, 0, n);
        }
        in.close();
        return new String(out.toByteArray(), Charset.forName("UTF-8"));
    }
}
