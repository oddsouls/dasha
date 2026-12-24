package com.oddsouls.dasha;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only the user's transcript grants authority and supplies the outgoing text. */
final class VoiceText {
    static final String DEFAULT_WORD = "Даша";
    private static final Pattern WORD = Pattern.compile("[a-zA-Zа-яА-ЯёЁ]{2,24}");
    private static final String TG = "(?:(?:telegram|телеграмм?)(?:е|а|у)?|телег[аиеу])";
    private static final String DEEP = "(?:deep[ -]?seek|дип[ -]?сик(?:а|е|у)?|дим(?:а|ы|у|е))";
    private static final String GEM = "(?:gemini|джемини|джиминай|джеминай|гемини)";
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern EXIT = Pattern.compile(
            "^дашк?а(?:\\s*[,.:!—–-]\\s*|\\s+)выход[.!?…]*$", FLAGS);
    private static final String CHAT = "(?:(?:в |из )?" + TG + " )?(?:в |из )?чат(?:е|а)? +";
    private static final Pattern CHAT_OPEN = Pattern.compile(
            "^(?:открой|зайди в) (?:в " + TG + " )?чат\\s+(.+?)(?: в " + TG + ")?$", FLAGS);
    private static final Pattern CHAT_OPEN_AND_READ = Pattern.compile(
            "^(?:открой|зайди в) (?:в " + TG + " )?чат\\s+(.+?)(?:[,.;]\\s*|\\s+)(?:и\\s+)?"
            + "прочитай (?:первое непрочитанное )?сообщение$", FLAGS);
    private static final Pattern CHAT_FIND = Pattern.compile(
            "^найди (?:мне )?сообщение(?: (?:по слову|со словом|по ключевому слову|ключевое слово))?[:,]?\\s+(.+)$", FLAGS);
    private static final Pattern CHAT_READ = Pattern.compile(
            "^(?:прочитай|покажи|получи|скопируй|зачитай) (?:последн(?:ий|ее|ие) )?(?:ответ|сообщени[ея]) "
            + CHAT + "(.+?)(?: (?:в )?" + TG + ")?$", FLAGS);
    private static final Pattern CHAT_SEND = Pattern.compile(
            "^(?:отправь|пошли|напиши) (?:сообщение )?" + CHAT
            + "(.+?)(?: (?:в )?" + TG + ")?(?:[:,] +| (?:текст|сообщение|с текстом)[:,]? +)(.+)$", FLAGS);
    private static final String REPLY_VERB = "^ответь\\s+(?:(?:в " + TG + "|пожалуйста)\\s+)?";
    private static final String REPLY_SEPARATOR = "(?:\\s*[:,]\\s*|\\s+[—–-]\\s+|\\s+текст[:,]?\\s+)";
    private static final String PERSON = TelegramRecipient.NAME_WORD;
    private static final String LAST_NAME = "(?!(?:текст|сообщение)(?=\\s|[:,]|$))" + PERSON;
    private static final Pattern REPLY_QUOTED = Pattern.compile(REPLY_VERB
            + "(?:«([^»\\r\\n]+)»|\"([^\"\\r\\n]+)\")(?:\\s+в " + TG + ")?"
            + "(?:" + REPLY_SEPARATOR + "|\\s+)(\\S.*)$", FLAGS | Pattern.DOTALL);
    private static final Pattern REPLY_NAMED = Pattern.compile(REPLY_VERB + "(" + PERSON + "(?:\\s+" + LAST_NAME
            + ")?)(?:\\s+в " + TG + ")?" + REPLY_SEPARATOR + "(\\S.*)$", FLAGS | Pattern.DOTALL);
    private static final Pattern REPLY_FULL_NAME = Pattern.compile(REPLY_VERB + "(" + PERSON + "\\s+" + LAST_NAME
            + ")(?:\\s+в " + TG + ")?\\s+(\\S.*)$", FLAGS | Pattern.DOTALL);
    private static final Pattern OTHER_REPLY_APP = Pattern.compile(
            "^(?:в|через|по)\\s+(?:whatsapp|ватсап[еау]?|вотсап[еау]?|gemini|джемини|джиминай|"
            + "deepseek|дипсик[еу]?|viber|вайбер[еу]?|signal|сигнал[еу]?|sms|смс)(?=\\s|[:,.!?]|$)", FLAGS);
    private static final Pattern SAVE = Pattern.compile(
            "^(?:отправь|запиши|сохрани|пошли) (?:сообщение )?(?:в " + TG + " )?в [«\"]?(?:избранное|со ?хран[её]нные сообщения)[»\"]?"
            + "(?: (?:в )?" + TG + ")?(?: (?:ровно )?(?:этот )?(?:текст|сообщение))?[:,]? +(.+)$", FLAGS);
    private static final Pattern TO_TELEGRAM = Pattern.compile(
            "^(?:отправь|пошли|напиши|сохрани|запиши) (?:сообщение )?в " + TG
            + "[:,]? +(?:текст[:,]? +|сообщение[:,]? +)?(.+)$", FLAGS);
    private static final String ZHANNA = "(?:жанна|жанне|жанну|жанны)";
    private static final Pattern GEMINI = Pattern.compile(
            "^(?:спроси (?:у )?|(?:узнай|уточни|выясни) у |передай |отправь (?:в )?|напиши (?:в )?)"
            + "(?:" + GEM + "|" + ZHANNA + ")[:,]? +(.+)$", FLAGS);
    private static final Pattern ASK_DEEP = Pattern.compile(
            "^(?:спроси (?:у )?|(?:узнай|уточни|выясни) у |передай |отправь (?:в )?|напиши (?:в )?)"
            + DEEP + "[:,]? +(.+)$", FLAGS);
    private static final Pattern DEEP_ATTACHMENT = Pattern.compile(
            "^(?:отправь|передай|пришли) (?:(?:в )?" + DEEP
            + " (файл|скриншот|снимок(?: экрана)?) (.+?)|(файл|скриншот|снимок(?: экрана)?) (.+?) (?:в )?"
            + DEEP + ")[.!]?$", FLAGS);

    private static final Pattern DATE_ORDER = Pattern.compile(
            "^(?:отправь|пошли|напиши|сохрани|запиши) (?:в " + TG + "(?: в избранное)?"
            + "|в (?:избранное|со ?хран[её]нные сообщения)(?: (?:в )?" + TG + ")?"
            + "|(в " + GEM + "|жанне))[:,]? +дату[.!…]*$", FLAGS);

    private static VoiceCommand.Tool dateDestination(String word, String text) {
        if (text.length() > 160) return null;
        String line = withoutAddress(word, text).replaceAll("\\s+", " ");
        Matcher order = DATE_ORDER.matcher(line);
        if (!order.matches()) return null;
        return order.group(1) == null ? VoiceCommand.Tool.SAVED : VoiceCommand.Tool.GEMINI;
    }

    // Only classify the next visible turn. Never convert or reconstruct the date.
    private static final Pattern DATE_TOKEN = Pattern.compile(
            "[0-9]{1,4}|ноль|нуль|один|два|две|три|четыре|пять|шесть|семь|восемь|девять"
            + "|(?:десят|одиннадцат|двенадцат|тринадцат|четырнадцат|пятнадцат|шестнадцат|семнадцат"
            + "|восемнадцат|девятнадцат|двадцат|тридцат)(?:ь|ое|ого|ый)"
            + "|(?:перв|втор|четверт|пят|шест|седьм|восьм|девят|сороков|тысячн)(?:ое|ого|ый|ой)"
            + "|третье|третьего|третий|сорок|пятьдесят|шестьдесят|семьдесят|восемьдесят|девяносто"
            + "|тысяча|тысячи|девятьсот|восемьсот|января|февраля|марта|апреля|мая|июня|июля"
            + "|августа|сентября|октября|ноября|декабря|год|года");

    private static boolean dictatedDate(String text) {
        if (text.length() > 200) return false;
        String[] parts = text.toLowerCase(Locale.ROOT).replace('ё', 'е').split("[\\s\\u00a0,./…–-]+");
        if (parts.length < 2) return false;
        for (String part : parts) if (!DATE_TOKEN.matcher(part).matches()) return false;
        return true;
    }

    private static final Pattern FILE = Pattern.compile(
            "^(?:прикрепи|пришли|передай|отправь) (?:в (?:этот чат|chatgpt) )?файл "
            + "([\\p{L}\\p{N}][\\p{L}\\p{N} _()-]{0,100}\\.(?:pdf|txt|jpg|jpeg|png))"
            + "(?: из загрузок| от димы| из (?:deepseek|дипсика))?(?: в (?:этот чат|chatgpt))?[.!]?$", FLAGS);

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
        if (s.matches("(?iu)" + DEEP)) return "DeepSeek";
        return s;
    }

    private static String chatTitle(String raw) {
        String value = raw.trim();
        if (value.startsWith("«") && value.endsWith("»") || value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2)
            value = value.substring(1, value.length() - 1).trim();
        return value;
    }

    private static String withoutAddress(String word, String text) {
        return text.trim().replaceFirst("(?iu)^(?:" + Pattern.quote(word)
                + "|дашка|даша|через дашу|попроси дашу|чат[ -]?джи[ -]?пи[ -]?ти|chatgpt)(?:\\s*[,.:!]\\s*|\\s+)", "")
                .replaceFirst("(?iu)^пожалуйста,?\\s+", "");
    }

    static VoiceCommand read(String word, String text, String id) {
        if (text == null || text.length() > 3200) return null;
        if (EXIT.matcher(text.replace('\u00a0', ' ').replace('\u202f', ' ').trim()).matches())
            return VoiceCommand.local(id, VoiceCommand.Tool.EXIT, null, null);
        String trimmed = text.trim();
        // Keep the original payload, even when speech recognition inserts line breaks.
        String line = withoutAddress(word, trimmed.replace('\u00a0', ' '));
        String original = trimmed.substring(trimmed.length() - line.length());
        if (line.matches("(?isu)^ответь\\s+.*")) return directTelegramReply(line, original, id);
        if (text.contains("\n") || text.contains("\r")) {
            String spoken = withoutAddress(word, text).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
            return reading(normalizeQuery(spoken), id);
        }
        // Match separators on a copy, then slice the original transcript at the same offset.
        if (DATE_ORDER.matcher(line).matches()) return null;
        Matcher m = DEEP_ATTACHMENT.matcher(line);
        if (m.matches()) {
            int index = m.group(1) != null ? 1 : 3;
            String value = m.group(index + 1);
            if ("файл".equalsIgnoreCase(m.group(index))) {
                Matcher file = FILE.matcher("Пришли файл " + value);
                if (!file.matches() || !value.equals(file.group(1))) return null;
                return VoiceCommand.local(id, VoiceCommand.Tool.DEEPSEEK_FILE, null, value);
            }
            return VoiceCommand.local(id, VoiceCommand.Tool.DEEPSEEK_SHOT, target(value), null);
        }
        m = ASK_DEEP.matcher(line);
        if (m.matches()) {
            if (m.group(1).matches("(?iu)^(?:файл|скриншот|снимок)(?: .*)?$")) return null;
            return VoiceCommand.local(id, VoiceCommand.Tool.DEEPSEEK, null, original.substring(m.start(1)));
        }
        m = FILE.matcher(line);
        if (m.matches()) return VoiceCommand.local(id, VoiceCommand.Tool.FILE, null, original.substring(m.start(1), m.end(1)));
        m = CHAT_SEND.matcher(line);
        if (m.matches()) return named(id, chatTitle(m.group(1)), original.substring(m.start(2)));
        m = SAVE.matcher(line);
        if (m.matches()) return VoiceCommand.local(id, VoiceCommand.Tool.SAVED, null, original.substring(m.start(1)));
        m = TO_TELEGRAM.matcher(line);
        if (m.matches()) {
            String body = original.substring(m.start(1));
            if (body.matches("(?iu)^(?:(?:в )?(?:чат|группу|канал|избранное)|текст|сообщение|для|пользователю|контакту)(?:[ ,.:!?].*)?$"))
                return null;
            return VoiceCommand.local(id, VoiceCommand.Tool.SAVED, null, body);
        }
        m = GEMINI.matcher(line);
        if (m.matches()) return VoiceCommand.local(id, VoiceCommand.Tool.GEMINI, null, original.substring(m.start(1)));
        m = TYPE.matcher(line);
        if (m.matches()) return VoiceCommand.local(id, VoiceCommand.Tool.TYPE, target(m.group(1)), original.substring(m.start(2)));
        if (line.matches("(?iu)^предложи инструмент[:,]? .+"))
            return VoiceCommand.local(id, VoiceCommand.Tool.SUGGEST, null, line.replaceFirst("(?iu)^предложи инструмент[:,]? +", ""));
        line = line.replaceFirst("[?!.…]+$", "").trim().replaceFirst("(?iu),? пожалуйста$", "");
        m = CHAT_OPEN_AND_READ.matcher(line);
        if (m.matches()) return openChat(id, m.group(1), true);
        m = CHAT_OPEN.matcher(line);
        if (m.matches()) return openChat(id, m.group(1), false);
        m = CHAT_FIND.matcher(line);
        if (m.matches()) {
            String keyword = chatTitle(m.group(1));
            if (keyword.length() > 200 || keyword.matches("(?iu)в (?:чате|телеграме|телеге)")) return null;
            return VoiceCommand.local(id, VoiceCommand.Tool.CHAT_FIND, null, keyword);
        }
        m = CHAT_READ.matcher(line);
        if (m.matches()) return named(id, chatTitle(m.group(1)), null);
        m = OPEN.matcher(line);
        if (m.matches()) return VoiceCommand.local(id, VoiceCommand.Tool.OPEN, target(m.group(1)), null);
        m = SHOT.matcher(line);
        if (m.matches()) return VoiceCommand.local(id, VoiceCommand.Tool.SCREENSHOT, target(m.group(1)), null);
        if (line.matches("(?iu)^(?:проверь|посмотри|прочитай)(?: мне)? " + TG + "$"))
            return VoiceCommand.local(id, VoiceCommand.Tool.TELEGRAM_UNREAD, null, null);
        String q = normalizeQuery(line);
        VoiceCommand reading = reading(q, id);
        if (reading != null) return reading;
        VoiceCommand.Tool tool;
        if (q.matches("(?:прочитай|зачитай) (?:мне )?(?:первое непрочитанное |непрочитанное )?сообщение"))
            tool = VoiceCommand.Tool.CHAT_FIRST;
        else if (q.matches("(?:прочитай|зачитай|покажи) (?:мне )?предыдущее сообщение"))
            tool = VoiceCommand.Tool.CHAT_PREVIOUS;
        else if (q.matches("(?:прочитай|зачитай|покажи) (?:мне )?следующее сообщение"))
            tool = VoiceCommand.Tool.CHAT_NEXT;
        else if (q.matches("(?:прочитай|скопируй|получи|зачитай|передай|дай) (?:мне )?(?:последний )?ответ (?:из |в |от )?" + DEEP))
            tool = VoiceCommand.Tool.DEEPSEEK_REPLY;
        else if (q.matches("(?:прочитай|скопируй|покажи|получи|зачитай|передай|дай) (?:мне )?(?:последний )?ответ (?:из |в |от )?(?:" + GEM + "|жанны)"))
            tool = VoiceCommand.Tool.GEMINI_REPLY;
        else if (q.matches("(?:прочитай|скопируй|зачитай|получи) (?:мне )?(?:в|из) " + TG + "(?: (?:последний ответ|последнее сообщение))?")
                || q.matches("(?:(?:прочитай|скопируй|передай|зачитай|получи) (?:мне )?)?(?:последн(?:ий|ее) )?(?:ответ|сообщение) (?:из |в |от )?" + TG))
            tool = VoiceCommand.Tool.TELEGRAM_REPLY;
        else if (q.matches("(?:список (?:установленных )?приложений|какие приложения установлены(?: на телефоне)?)"))
            tool = VoiceCommand.Tool.APPS;
        else if (q.matches("список команд(?: даши)?|что умеет даша")) return VoiceCommand.read("TOOLS D" + id, id);
        else return null;
        return VoiceCommand.local(id, tool, null, null);
    }

    private static VoiceCommand directTelegramReply(String line, String original, String id) {
        Matcher quoted = REPLY_QUOTED.matcher(line);
        if (quoted.matches()) {
            String name = quoted.group(1) != null ? quoted.group(1) : quoted.group(2);
            String message = original.substring(quoted.start(3));
            return OTHER_REPLY_APP.matcher(message).find() ? null : named(id, name.trim(), message);
        }
        Matcher m = REPLY_NAMED.matcher(line);
        if (!m.matches()) {
            m = REPLY_FULL_NAME.matcher(line);
            if (!m.matches()) return null;
        }
        String person = m.group(1).trim();
        String message = original.substring(m.start(2));
        if (OTHER_REPLY_APP.matcher(message).find()
                || person.matches("(?iu)^(?:мне|ему|ей|им|нам|всем|себе|в|через|пожалуйста)(?:\\s.*)?$")
                || person.matches("(?iu).*\\s+(?:и|или|либо)$")) return null;
        if ("Избранное".equalsIgnoreCase(person) || "Saved Messages".equalsIgnoreCase(person))
            return named(id, person, message);
        return VoiceCommand.replyToPerson(id, person, message);
    }

    private static String normalizeQuery(String line) {
        return line.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[\\s\\u00a0\\u202f]+", " ")
                .replaceFirst("^(?:ну |а )", "")
                .replaceFirst("^(?:скажи|проверь|узнай|покажи|подскажи|измерь|назови|запроси)(?: мне)?[, ]+", "")
                .replaceFirst("^пожалуйста[, ]+", "")
                .replaceFirst("^(?:еще раз|снова|повторно) ", "")
                .replaceFirst("^(?:у даши|через дашу)[, ]+", "")
                .replaceFirst("[ ?!.,…]+дашк?а\\s*[,!]?\\s+ты (?:тут|здесь|на связи)[ ?!.…]*$", "")
                .replaceFirst("[ ?!.…]+$", "")
                .replaceFirst(",? (?:у даши|через дашу|пожалуйста|дашк?а)$", "");
    }

    private static VoiceCommand reading(String q, String id) {
        if (q.length() > 200) return null;
        VoiceCommand.Tool tool;
        if (timeRequest(q)) tool = VoiceCommand.Tool.TIME;
        else if (q.matches("(?:(?:какой|каков|сколько|сколько процентов) )?(?:сейчас )?(?:осталось )?(?:уровень |процент )?(?:заряд[а]?|зарядки|батарея|батареи|батарейки|аккумулятора)(?: (?:телефона|на телефоне|аккумулятора|батареи|батарейки|осталось|сейчас|в процентах|у телефона))*"))
            tool = VoiceCommand.Tool.BATTERY;
        else if (telegramUnread(q)) tool = VoiceCommand.Tool.TELEGRAM_UNREAD;
        else if (q.matches("(?:(?:какая|какое) )?(?:сейчас )?(?:(?:средняя|текущая|среднее|текущее) )?(?:мощность|энергопотребление|потребление(?: электроэнергии)?)(?: (?:телефона|на телефоне|за (?:15|пятнадцать) секунд|сейчас))*"))
            tool = VoiceCommand.Tool.POWER;
        else return null;
        return VoiceCommand.local(id, tool, null, null);
    }

    private static boolean telegramUnread(String q) {
        return q.matches("(?:почитай |прочитай |зачитай |посмотри |проверь )?"
                        + "(?:(?:есть ли|были ли|какие|что за|поступили ли|пришли ли) )?"
                        + "(?:новые|непрочитанные|новых|непрочитанных)(?: мне)? сообщени[яй] (?:в|из) " + TG)
                || q.matches("(?:что нового|есть что новое|есть ли что новое) в " + TG)
                || q.matches("(?:есть ли|были ли|пришли ли) сообщени[яй] в " + TG);
    }

    private static boolean timeRequest(String q) {
        return q.matches("(?:(?:какой[, ]+)?который (?:сейчас )?час|какой (?:сейчас )?час|сколько (?:сейчас )?врем(?:ени|я)|какое (?:сейчас )?время|время)(?: (?:на телефоне|сейчас|в телефоне))?");
    }

    private static VoiceCommand openChat(String id, String raw, boolean read) {
        String title = chatTitle(raw);
        if (title.isEmpty() || title.length() > 100 || title.contains("«") || title.contains("»")) return null;
        return VoiceCommand.local(id, read ? VoiceCommand.Tool.CHAT_FIRST : VoiceCommand.Tool.CHAT_OPEN, title, null);
    }

    private static VoiceCommand named(String id, String chat, String text) {
        if (chat.isEmpty() || chat.length() > 100 || chat.contains(":") || chat.contains("«") || chat.contains("»")) return null;
        if (text != null && ("Избранное".equalsIgnoreCase(chat) || "Saved Messages".equalsIgnoreCase(chat)))
            return VoiceCommand.local(id, VoiceCommand.Tool.SAVED, null, text);
        return VoiceCommand.local(id, text == null ? VoiceCommand.Tool.CHAT_READ : VoiceCommand.Tool.CHAT_SEND, chat, text);
    }

    static final class Scan {
        private final String expectedReply;
        private final Set<Integer> replyNodes = new HashSet<>();

        Scan() { this(null); }

        Scan(String expectedReply) {
            this.expectedReply = expectedReply == null ? null : normalizeReply(expectedReply);
        }

        private static String normalizeReply(String text) {
            return text.trim().replaceAll("[\\s\\u00a0\\u202f]+", " ");
        }

        Set<Integer> replyNodes() { return replyNodes; }

        private int bottom = Integer.MIN_VALUE;
        private String phrase;
        private long identity;
        private boolean ambiguous;
        private String preceding;
        private int precedingY = Integer.MIN_VALUE;
        private String reason = "";
        static boolean userPosition(int left, int right, boolean frame) {
            // Vivo's user text ends at 89% of the screen width, its bubble at 94%.
            return left >= 18 && (frame || left >= 24 && right >= 86 && right <= 91);
        }
        private int receiptY = Integer.MIN_VALUE;

        void observe(String text, int leftPercent, int y, int nodeId) {
            if (text == null || text.isEmpty()) return;
            if (leftPercent < 18) return;
            if (expectedReply != null && !expectedReply.isEmpty()) {
                String candidate = normalizeReply(text);
                if (candidate.equals(expectedReply) || candidate.startsWith(expectedReply + " ")) replyNodes.add(nodeId);
            }
            if (text.startsWith("Dasha phone bridge.") || text.startsWith("Phone commands.") || text.startsWith("Результат Даши.")
                    || text.startsWith("Ошибка Даши.") || text.startsWith(VoiceCommand.SPEECH_RULE))
                receiptY = Math.max(receiptY, y);
            if (y < bottom) {
                if (y > precedingY) {
                    precedingY = y;
                    preceding = text;
                } else if (y == precedingY && !text.equals(preceding)) preceding = null;
                return;
            }
            if (y == bottom) {
                if (!text.equals(phrase)) ambiguous = true;
                return;
            }
            precedingY = bottom;
            preceding = ambiguous ? null : phrase;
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
            if (command == null && preceding != null && precedingY > receiptY && dictatedDate(phrase)) {
                VoiceCommand.Tool destination = dateDestination(word, preceding);
                if (destination != null) command = VoiceCommand.local(id, destination, null, phrase);
            }
            if (command == null && dateDestination(word, phrase) != null) {
                reason = "Жду продиктованную дату в следующей реплике";
                return null;
            }
            if (command == null) { reason = "Видимая реплика не соответствует поручению"; return null; }
            if (command.tool != null && command.tool.switchesApp() && !ready && !receiptVisible()) {
                reason = "На экране нет начала диалога. Переключение отменено";
                return null;
            }
            return command;
        }
    }
}
