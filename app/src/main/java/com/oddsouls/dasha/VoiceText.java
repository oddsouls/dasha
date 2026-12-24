package com.oddsouls.dasha;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Local grammar for a user's voice transcript. Never parse an assistant reply. */
final class VoiceText {
    static final String DEFAULT_WORD = "Даша";
    private static final Pattern WORD = Pattern.compile("[a-zA-Zа-яА-ЯёЁ]{2,24}");
    private static final String TG = "(?:telegram|телеграмм?)(?:е|а)?";
    private static final String GEM = "(?:gemini|джемини|джиминай|джеминай|гемини)";
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final String CHAT = "(?:(?:в |из )?" + TG + " )?(?:в |из )?чат(?:е|а)? +";
    private static final Pattern CHAT_READ = Pattern.compile(
            "^(?:прочитай|покажи|получи|скопируй|зачитай) (?:последн(?:ий|ее|ие) )?(?:ответ|сообщени[ея]) "
            + CHAT + "(.+?)(?: (?:в )?" + TG + ")?$", FLAGS);
    private static final Pattern CHAT_SEND = Pattern.compile(
            "^(?:отправь|пошли|напиши) (?:сообщение )?" + CHAT
            + "(.+?)(?: (?:в )?" + TG + ")?(?:[:,] +| (?:текст|сообщение|с текстом)[:,]? +)(.+)$", FLAGS);
    private static final Pattern SAVE = Pattern.compile(
            "^(?:отправь|запиши|сохрани|пошли) (?:сообщение )?(?:в " + TG + " )?в [«\"]?избранное[»\"]?"
            + "(?: (?:в )?" + TG + ")?(?: (?:ровно )?(?:этот )?(?:текст|сообщение))?[:,]? +(.+)$", FLAGS);
    private static final Pattern GEMINI = Pattern.compile(
            "^(?:спроси (?:у )?|отправь (?:в )?|напиши в )" + GEM + "[:,]? +(.+)$", FLAGS);
    private static final Pattern TYPE = Pattern.compile(
            "^(?:введи|напечатай|впиши)(?: в (" + TG + "|" + GEM + "))?(?: текст)?[:,]? +(.+)$", FLAGS);
    private static final Pattern OPEN = Pattern.compile("^(?:открой|запусти) (?:приложение )?(.{1,160})$", FLAGS);
    private static final Pattern SHOT = Pattern.compile(
            "^(?:сделай|покажи|пришли|передай|дай) (?:скриншот|скрин|снимок)(?: экрана)?(?: (?:приложения |в )?(.{1,160}))?$", FLAGS);

    static boolean validWord(String word) { return word != null && WORD.matcher(word).matches(); }

    private static String target(String s) {
        if (s == null) return null;
        if (s.matches("(?iu)" + TG)) return "Telegram";
        if (s.matches("(?iu)" + GEM)) return "Gemini";
        return s;
    }

    private static String payload(String raw) {
        String value = raw.trim();
        if (value.startsWith("«") && value.endsWith("»") || value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2)
            value = value.substring(1, value.length() - 1).trim();
        return value;
    }

    static VoiceCommand read(String word, String text, String id) {
        if (text == null || text.length() > 3200 || text.contains("\n") || text.contains("\r")) return null;
        String line = text.trim().replaceFirst("(?iu)^(?:" + Pattern.quote(word)
                + "|даша|через дашу|попроси дашу|чат[ -]?джи[ -]?пи[ -]?ти|chatgpt)[,:!]?\\s+", "")
                .replaceFirst("(?iu)^пожалуйста,?\\s+", "");
        Matcher m = CHAT_SEND.matcher(line);
        if (m.matches()) return named(id, payload(m.group(1)), payload(m.group(2)));
        m = SAVE.matcher(line);
        if (m.matches()) return VoiceCommand.local(id, VoiceCommand.Tool.SAVED, null, payload(m.group(1)));
        m = GEMINI.matcher(line);
        if (m.matches()) return VoiceCommand.local(id, VoiceCommand.Tool.GEMINI, null, payload(m.group(1)));
        m = TYPE.matcher(line);
        if (m.matches()) return VoiceCommand.local(id, VoiceCommand.Tool.TYPE, target(m.group(1)), payload(m.group(2)));
        if (line.matches("(?iu)^предложи инструмент[:,]? .+"))
            return VoiceCommand.local(id, VoiceCommand.Tool.SUGGEST, null, line.replaceFirst("(?iu)^предложи инструмент[:,]? +", ""));
        line = line.replaceFirst("[?!.…]+$", "").trim().replaceFirst("(?iu),? пожалуйста$", "");
        m = CHAT_READ.matcher(line);
        if (m.matches()) return named(id, payload(m.group(1)), null);
        m = OPEN.matcher(line);
        if (m.matches()) return VoiceCommand.local(id, VoiceCommand.Tool.OPEN, target(m.group(1)), null);
        m = SHOT.matcher(line);
        if (m.matches()) return VoiceCommand.local(id, VoiceCommand.Tool.SCREENSHOT, target(m.group(1)), null);
        String q = line.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("\\s+", " ")
                .replaceFirst("^(?:скажи|проверь|узнай|покажи|подскажи|измерь|назови|запроси)(?: мне)?[, ]+", "")
                .replaceFirst("^(?:еще раз|снова|повторно) ", "");
        VoiceCommand.Tool tool;
        if (q.matches("(?:прочитай|скопируй|покажи|получи|зачитай) (?:последний )?ответ (?:из |в |от )?" + GEM))
            tool = VoiceCommand.Tool.GEMINI_REPLY;
        else if (q.matches("(?:(?:прочитай|скопируй|передай|зачитай|получи) )?(?:последн(?:ий|ее) )?(?:ответ|сообщение) (?:из |в |от )?" + TG))
            tool = VoiceCommand.Tool.TELEGRAM_REPLY;
        else if (q.matches("(?:который (?:сейчас )?час|сколько (?:сейчас )?времени|какое (?:сейчас )?время|время)(?: (?:на телефоне|сейчас|в телефоне))?"))
            tool = VoiceCommand.Tool.TIME;
        else if (q.matches("(?:а )?(?:(?:какой|каков|сколько|сколько процентов) )?(?:сейчас )?(?:уровень |процент )?(?:заряд[а]?|батарея)(?: (?:телефона|на телефоне|аккумулятора|батареи|батарейки|осталось|сейчас|в процентах|у телефона))*"))
            tool = VoiceCommand.Tool.BATTERY;
        else if (q.matches("(?:(?:какая|какое) )?(?:сейчас )?(?:(?:средняя|текущая|среднее|текущее) )?(?:мощность|энергопотребление|потребление(?: электроэнергии)?)(?: (?:телефона|на телефоне|за (?:15|пятнадцать) секунд|сейчас))*"))
            tool = VoiceCommand.Tool.POWER;
        else if (q.matches("(?:список (?:установленных )?приложений|какие приложения установлены(?: на телефоне)?)"))
            tool = VoiceCommand.Tool.APPS;
        else if (q.matches("список команд(?: даши)?|что умеет даша")) return VoiceCommand.read("TOOLS D" + id, id);
        else return null;
        return VoiceCommand.local(id, tool, null, null);
    }

    private static VoiceCommand named(String id, String chat, String text) {
        if (chat.isEmpty() || chat.length() > 100 || chat.contains(":") || chat.contains("«") || chat.contains("»")) return null;
        if (text != null && ("Избранное".equalsIgnoreCase(chat) || "Saved Messages".equalsIgnoreCase(chat)))
            return VoiceCommand.local(id, VoiceCommand.Tool.SAVED, null, text);
        return VoiceCommand.local(id, text == null ? VoiceCommand.Tool.CHAT_READ : VoiceCommand.Tool.CHAT_SEND, chat, text);
    }

    static final class Scan {
        private int bottom = Integer.MIN_VALUE;
        private String phrase;
        private long identity;
        private boolean ambiguous;
        private String reason = "";
        static boolean userPosition(int left, int right, boolean frame) {
            // Vivo's user text ends at 89% of the screen width, its bubble at 94%.
            return left >= 18 && (frame || left >= 24 && right >= 86 && right <= 91);
        }
        private int receiptY = Integer.MIN_VALUE;

        void observe(String text, int leftPercent, int y, int nodeId) {
            if (leftPercent < 18 || text == null || text.isEmpty()) return;
            if (text.startsWith("Dasha phone bridge.") || text.startsWith("Результат Даши.")
                    || text.startsWith("Ошибка Даши.") || text.startsWith(VoiceCommand.SPEECH_RULE))
                receiptY = Math.max(receiptY, y);
            if (y < bottom) return;
            if (y == bottom && !text.equals(phrase)) { ambiguous = true; return; }
            bottom = y;
            ambiguous = false;
            phrase = text;
            identity = ((long) nodeId << 32) ^ (text.hashCode() & 0xffffffffL);
        }

        long question() { return identity; }
        boolean receiptVisible() { return receiptY != Integer.MIN_VALUE; }
        String reason() { return reason; }

        VoiceCommand request(String word, String id, long previous, boolean ready) {
            if (ambiguous) { reason = "Несколько текстов в одной реплике"; return null; }
            if (identity == 0) { reason = "Справа нет видимой реплики пользователя"; return null; }
            if (bottom <= receiptY) { reason = "Жду вопрос после ответа Даши"; return null; }
            if (identity == previous) { reason = "Эту реплику уже проверили"; return null; }
            VoiceCommand command = read(word, phrase, id);
            if (command == null) { reason = "Видимая реплика не соответствует поручению"; return null; }
            if (command.tool != null && command.tool.switchesApp() && !ready && !receiptVisible()) {
                reason = "Не подтверждено начало диалога. Переключение отменено";
                return null;
            }
            return command;
        }
    }
}
