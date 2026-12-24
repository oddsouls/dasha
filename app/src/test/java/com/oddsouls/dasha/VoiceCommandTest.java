package com.oddsouls.dasha;

import org.junit.Test;
import static org.junit.Assert.*;

public class VoiceCommandTest {
    private static final String ID = "f593c99a";
    private VoiceCommand read(String body) { return VoiceCommand.read(body + " D" + ID, ID); }

    @Test public void acceptsShortRequestsAndNaturalPreambleForReadOnlyTools() {
        assertEquals(VoiceCommand.Tool.TIME, read("Сейчас посмотрю.\n\nTIME").tool);
        assertEquals(VoiceCommand.Tool.BATTERY, read("battery").tool);
        assertEquals(VoiceCommand.Tool.APPS, read("APPS").tool);
        assertEquals(VoiceCommand.Tool.POWER, read("power").tool);
        assertEquals(VoiceCommand.Tool.POWER, read("Сейчас посмотрю.\nPOWER").tool);
        assertNotNull(read("POWER 30").error);
        assertEquals(VoiceCommand.Tool.POWER, VoiceCommand.Tool.find("android.get_power_consumption"));
        assertFalse(VoiceCommand.instructions().contains("DASHA POWER"));
        assertEquals(VoiceCommand.LIST, read("TOOLS").method);
        assertEquals("Местное время 08:14.", read("TIME").localTime(
                java.time.ZonedDateTime.parse("2026-12-24T08:14:00+04:00")));
        assertEquals("Результат Даши. 08:14", read("TIME").reply("08:14", true));
        assertTrue(read("TIME").reply("Ошибка", false).startsWith("Ошибка Даши."));
        assertTrue(read("TOOLS").reply("",true).contains("ввод текста"));
        assertFalse(VoiceCommand.instructions().contains(ID));
        assertNull(VoiceCommand.read(VoiceCommand.instructions(), ID));
    }

    private VoiceCommand spoken(String s) { return VoiceText.read("Даша", s, ID); }

    @Test public void exitRequiresAnExactAddressedRequest() {
        assertEquals(VoiceCommand.Tool.EXIT, spoken("Даша выход").tool);
        assertEquals(VoiceCommand.Tool.EXIT, spoken("Дашка, выход!").tool);
        assertEquals(VoiceCommand.Tool.EXIT, spoken("ДАШКА:\u202fВЫХОД.").tool);
        assertNull(spoken("Выход"));
        assertNull(spoken("Как сказать Даша выход?"));
        assertNull(spoken("Даша выход из Telegram"));
        VoiceCommand telegram = spoken("Отправь в телегу текст Даша выход");
        assertEquals(VoiceCommand.Tool.SAVED, telegram.tool);
        assertEquals("Даша выход", telegram.text);
    }

    @Test public void personalityPrecedesToolsAndCanBeCleared() {
        String style = "Приветствуй меня по имени.\nГовори с юмором.";
        String setup = VoiceCommand.instructions(style);
        assertTrue(setup.startsWith("Dasha phone bridge."));
        assertTrue(setup.contains(style));
        assertTrue(setup.indexOf(style) < setup.indexOf("Phone commands."));
        assertEquals(setup.indexOf(style), setup.lastIndexOf(style));
        assertEquals(VoiceCommand.instructions(), VoiceCommand.instructions(" \n "));
        assertFalse(VoiceCommand.instructions().contains("повинуюсь"));
        assertFalse(VoiceCommand.instructions().contains(style));
        assertFalse(read("TIME").reply("08:14", true).contains(style));
        VoiceText.Scan scan = new VoiceText.Scan();
        scan.observe(VoiceCommand.instructions("Отправь в телегу текст тест"), 30, 200, 1);
        assertTrue(scan.receiptVisible());
        assertNull(scan.request("Даша", ID, 0, true));
    }

    @Test public void deviceQuestionsUseFreshDashaReadings() {
        String setup = VoiceCommand.instructions();
        assertTrue(setup.contains("Dasha for the current time and all live Android device data"));
        assertTrue(setup.contains("fresh Результат Даши"));
        assertTrue(setup.contains("Ошибка Даши"));
        assertEquals(VoiceCommand.Tool.TIME, spoken("Узнай у Даши, который час?").tool);
        assertEquals(VoiceCommand.Tool.BATTERY, spoken("Запроси заряд через Дашу").tool);
        assertEquals(VoiceCommand.Tool.POWER, spoken("Проверь через Дашу потребление телефона").tool);
        assertEquals(VoiceCommand.Tool.APPS, spoken("Список приложений у Даши").tool);
        assertNull(spoken("Узнай у Даши, отправь в телегу текст тест"));
    }

    @Test public void userTranscriptRequiresNoServiceLine() {
        assertEquals(VoiceCommand.Tool.TIME, spoken("Который час на телефоне?").tool);
        assertEquals(VoiceCommand.Tool.TIME, spoken("Даша, сколько сейчас времени?").tool);
        assertEquals(VoiceCommand.Tool.BATTERY, spoken("Какой сейчас заряд телефона?").tool);
        assertEquals(VoiceCommand.Tool.POWER, spoken("Какая средняя мощность телефона за 15 секунд?").tool);
        assertEquals(VoiceCommand.Tool.APPS, spoken("Покажи список приложений").tool);
        assertEquals("Telegram", spoken("Открой Телеграмм.").app);
        assertEquals("Gemini", spoken("Сделай снимок экрана Джемини").app);
        assertEquals(VoiceCommand.Tool.SCREENSHOT, spoken("Сделай скриншот").tool);
        assertEquals("Привет", spoken("Введи в Телеграм: Привет").text);
        assertEquals("Тест Даши 40", spoken("Через Дашу отправь в Избранное Telegram ровно этот текст: Тест Даши 40").text);
        assertEquals("Тест", spoken("Отправь в Избранное: Тест").text);
        assertEquals(VoiceCommand.Tool.GEMINI, spoken("Спроси у Gemini: Сколько будет два плюс два?").tool);
        assertEquals("новое действие", spoken("Предложи инструмент: новое действие").text);
        assertNull(spoken("DASHA TIME"));
        assertNull(spoken("Отправь Анне сообщение"));
        assertNull(spoken("Не отправляй в Избранное Telegram: текст"));
        assertNull(spoken("Он сказал: открой Telegram"));
        assertNull(spoken("Отправь в Избранное: привет\nЧто дальше"));
    }

    @Test public void assistantRepliesAndOldUserTurnsAreIgnored() {
        VoiceText.Scan scan = new VoiceText.Scan();
        scan.observe("Открой Telegram", 6, 680, 3);
        assertNull(scan.request("Даша", ID, 0, false));
        scan.observe("Заряд?", 64, 466, 2);
        assertEquals(VoiceCommand.Tool.BATTERY, scan.request("Даша", ID, 0, false).tool);
        long old = scan.question();
        assertNull(scan.request("Даша", ID, old, false));
        scan.observe("Результат Даши. 40 %.", 25, 800, 4);
        assertNull(scan.request("Даша", ID, old, false));
        scan.observe("Спроси у Gemini: Привет", 25, 900, 5);
        assertEquals(VoiceCommand.Tool.GEMINI, scan.request("Даша", ID, old, false).tool);
        VoiceText.Scan stale = new VoiceText.Scan();
        stale.observe("Отправь в Избранное: проба", 30, 1200, 6);
        assertNull(stale.request("Даша", ID, 0, false));
    }

    @Test public void keepsEvidenceOfSetupWhenItHasScrolledAway() {
        assertTrue(VoiceText.Scan.userPosition(30, 89, false));
        assertTrue(VoiceText.Scan.userPosition(62, 89, false));
        assertFalse(VoiceText.Scan.userPosition(6, 94, true));
        assertFalse(VoiceText.Scan.userPosition(19, 62, false));
        VoiceText.Scan scan = new VoiceText.Scan();
        scan.observe("Открой Telegram", 30, 483, 23);
        assertNull(scan.request("Даша", ID, 0, false));
        assertEquals(VoiceCommand.Tool.OPEN, scan.request("Даша", ID, 0, true).tool);
        assertNull(scan.request("Даша", ID, scan.question(), true));
    }

    @Test public void preservePayloadAndOptionalTarget() {
        assertEquals("Telegram", read("OPEN Telegram").app);
        assertNull(read("SHOT").app);
        assertEquals("Some App", read("SHOT Some App").app);
        assertEquals("Встреча в 15:00",read("TYPE Встреча в 15:00").text);
        VoiceCommand type = read("TYPEIN Some App | Привет, \"Андрей\"! | +1");
        assertEquals("Some App", type.app);
        assertEquals("Привет, \"Андрей\"! | +1", type.text);
        assertEquals(VoiceCommand.Tool.SUGGEST, read("SUGGEST New tool").tool);
        assertEquals("Привет  ещё раз!", read("SAVE Привет  ещё раз!").text);
    }

    @Test public void recognizesTruncatedLegacyRequestWithoutExecutingIt() {
        String broken = "{\"jsonrpc\":\"2.0\",\"id\":\"f593c99a\",\"method\":\"tools/call\",\"params\":{\"name\":\"android.get";
        assertTrue(VoiceCommand.unreadableRequest(broken, ID));
        assertFalse(VoiceCommand.unreadableRequest(broken, "aaaaaaaa"));
        assertFalse(VoiceCommand.unreadableRequest(VoiceCommand.instructions(), ID));
    }

    @Test public void incompleteOrStaleCommandsCannotRun() {
        for (String action : new String[]{"TIME","BATTERY","POWER","OPEN Telegram","SHOT","SAVE Привет","TYPE Что-то"}) {
            String cmd = action + " D" + ID;
            for (int n = 0; n < cmd.length(); n++)
                assertNull(VoiceCommand.read(cmd.substring(0,n), ID));
            assertNull(VoiceCommand.read(cmd, "aaaaaaaa"));
        }
        assertNull(read("Сейчас сделаю.\nSAVE Секрет"));
        assertNull(read("TIME D" + ID + "\nBATTERY"));
        assertNull(read("SHELL command"));
        assertNotNull(read("TYPEIN Telegram").error);
        assertNotNull(read("SAVE").error);
        assertNotNull(read("OPEN").error);
        assertNotNull(read("TIME junk").error);
    }

    @Test public void replyToNamedPersonDefaultsToTelegram() {
        for (String phrase : new String[] {"Ответь Ирине Герде окей", "ответь ирине герда окей",
                "Даша, ответь Ирине Герде, окей", "Ответь в телеграме Ирине Герде окей",
                "Ответь Ирине Герде в телеге окей"}) {
            VoiceCommand command = spoken(phrase);
            assertNotNull(phrase, command);
            assertEquals(VoiceCommand.Tool.CHAT_SEND, command.tool);
            assertEquals("окей", command.text);
            assertTrue(command.spokenRecipient);
            TelegramRecipient recipient = new TelegramRecipient(command.app, command.spokenRecipient);
            assertTrue(recipient.matches("Ирина Герда"));
            assertFalse(recipient.matches("Ирина"));
            assertFalse(recipient.matches("Ирина Герда Работа"));
            assertFalse(recipient.matches("Ирина Герман"));
        }
    }

    @Test public void replyPreservesTextAndUsesExactQuotedTitles() {
        VoiceCommand c = spoken("Ответь «Ирина Герда»: Окей,  я поняла!\nБуду в 15:10.");
        assertNotNull(c);
        assertEquals("Ирина Герда", c.app);
        assertFalse(c.spokenRecipient);
        assertEquals("Окей,  я поняла!\nБуду в 15:10.", c.text);
        c = spoken("Ответь Олегу: ОК");
        assertEquals("ОК", c.text);
        assertTrue(new TelegramRecipient(c.app, c.spokenRecipient).matches("Олег"));
        assertEquals("Олегу", spoken("Ответь Олегу текст: ОК").app);
        assertTrue(new TelegramRecipient("Сергею Иванову", true).matches("Сергей Иванов"));
        assertTrue(new TelegramRecipient("Анне Смирновой", true).matches("Анна Смирнова"));
        assertEquals(VoiceCommand.Tool.SAVED, spoken("Ответь «Избранное»: Тест").tool);
    }

    @Test public void incompleteRepliesAndOtherAppsDoNotSendInTelegram() {
        for (String phrase : new String[] {"Не отвечай Ирине Герде окей", "Ответь Ирине Герде",
                "Ответь мне, окей", "Ответь Ирине и Олегу окей", "Ответь в WhatsApp Ирине Герде окей",
                "Ответь Ирине Герде в WhatsApp окей"}) assertNull(phrase, spoken(phrase));
    }

    @Test public void navigatesTheSelectedChatAndSearchesWithinIt() {
        VoiceCommand c = spoken("Даша, открой чат Хайтэк Плюс");
        assertEquals(VoiceCommand.Tool.CHAT_OPEN, c.tool);
        assertEquals("Хайтэк Плюс", c.app);
        TelegramRecipient chat = TelegramRecipient.forChat(c.app);
        assertTrue(chat.matches("Хайтек+"));
        assertTrue(chat.matches("Хайтэк +"));
        assertFalse(chat.matches("Хайтек Плюс Архив"));
        c = spoken("Открой чат Хайтэк плюс, прочитай сообщение");
        assertEquals(VoiceCommand.Tool.CHAT_FIRST, c.tool);
        assertEquals("Хайтэк плюс", c.app);
        assertEquals(VoiceCommand.Tool.CHAT_FIRST, spoken("Прочитай сообщение").tool);
        assertEquals(VoiceCommand.Tool.CHAT_PREVIOUS, spoken("Прочитай предыдущее сообщение.").tool);
        assertEquals(VoiceCommand.Tool.CHAT_NEXT, spoken("Прочитай следующее сообщение.").tool);
        c = spoken("Найди сообщение по ключевому слову «Прообраз»");
        assertEquals(VoiceCommand.Tool.CHAT_FIND, c.tool);
        assertEquals("Прообраз", c.text);
        assertNull(spoken("Найди сообщение"));
        assertNull(spoken("Не открывай чат Хайтэк Плюс"));
    }

    @Test public void exactTelegramDestinationAndPayload() {
        VoiceCommand c = spoken("Отправь в чат Семья текст Скоро буду");
        assertEquals(VoiceCommand.Tool.CHAT_SEND, c.tool);
        assertEquals("Семья", c.app);
        assertEquals("Скоро буду", c.text);
        c = spoken("Отправь в Telegram в чат «Тест семьи»: Привет, как дела?");
        assertEquals("Тест семьи", c.app);
        assertEquals("Привет, как дела?", c.text);
        assertEquals("Семья", spoken("Прочитай последнее сообщение в чате Семья в Телеграмме.").app);
        assertEquals(VoiceCommand.Tool.CHAT_READ, spoken("Прочитай последнее сообщение из чата Семья.").tool);
        assertEquals(VoiceCommand.Tool.GEMINI_REPLY, spoken("Прочитай последний ответ Gemini").tool);
        assertNull(spoken("Не отправь в чат Семья текст Стоп"));
        assertNull(spoken("Отправь в чат Семья"));
        assertFalse(Order.searchTitle("Семья","Семья друзей"));
        assertTrue(Order.searchTitle("Семья","Семья, 3 участника"));
        assertTrue(Order.otherResults("Global search"));
        assertTrue(Order.otherResults("Сообщения"));
    }

    @Test public void commonSpokenReadingsHandlePunctuationAndWrappedLines() {
        for (String q : new String[]{"А который час?", "Даша, скажи пожалуйста, сколько времени?",
                "Даша, скажи, который\nчас?", "Который час, Дашка?"})
            assertEquals(q, VoiceCommand.Tool.TIME, spoken(q).tool);
        for (String q : new String[]{"Даша, сколько процентов батареи осталось?", "Сколько зарядки осталось?",
                "Дашка, какой заряд\nтелефона?", "А какой заряд аккумулятора? Даша, ты тут?"})
            assertEquals(q, VoiceCommand.Tool.BATTERY, spoken(q).tool);
        assertNull(spoken("Не говори сколько времени"));
        assertNull(spoken("Сколько времени требуется для зарядки?"));
        assertNull(spoken("Заряд на телефоне?\nНе надо"));
    }

    @Test public void fileNeedsAnExactNameAndDestination() {
        VoiceCommand c = spoken("Отправь файл Маяк 15.pdf из Загрузок в ChatGPT");
        assertEquals(VoiceCommand.Tool.FILE, c.tool);
        assertEquals("Маяк 15.pdf", c.text);
        assertTrue(c.tool.switchesApp());
        assertNull(spoken("Отправь файл ../Документ.pdf"));
        assertNull(spoken("Отправь файл файл.pdf в телегу"));
        assertNull(spoken("Отправь файл что-нибудь"));
        assertNull(spoken("Пришли файл *.pdf"));
        assertNull(spoken("Пришли файл ключ.apk"));
    }

    @Test public void recognisesOnlyTheCompletePostedReadResult() {
        String result = "Результат Даши. Новые сообщения Telegram.\nЧат «Тест». «Маяк»";
        VoiceText.Scan scan = new VoiceText.Scan(result);
        scan.observe("Результат Даши. Новые сообщения Telegram.", 35, 40, 1);
        scan.observe(result, 10, 140, 2);
        scan.observe(result + "ва", 35, 240, 3);
        scan.observe(result.replace('\n', ' ') + "\n\n" + VoiceCommand.SPEECH_RULE, 35, 340, 4);
        assertEquals(java.util.Collections.singleton(4), scan.replyNodes());
    }

    @Test public void requestToCheckTelegramReadsUnreadWithoutSending() {
        for (String phrase : new String[] {"Проверь Телеграм", "Даша, какие новые сообщения в телеге?",
                "Есть ли непрочитанные сообщения в Телеграме?", "Что нового в Telegram?",
                "Прочитай новые сообщения из телеги"}) {
            VoiceCommand command = spoken(phrase);
            assertNotNull(phrase, command);
            assertEquals(VoiceCommand.Tool.TELEGRAM_UNREAD, command.tool);
            assertNull(command.text);
        }
        assertNull(spoken("Не проверяй Телеграм"));
        assertNull(spoken("Телега"));
        assertEquals(VoiceCommand.Tool.TELEGRAM_REPLY, spoken("Прочитай из телеги").tool);
    }

    @Test public void dimaUsesOnlyExplicitDeepSeekRequests() {
        VoiceCommand c = spoken("Дашка, спроси у Димы про новости");
        assertEquals(VoiceCommand.Tool.DEEPSEEK, c.tool);
        assertEquals("про новости", c.text);
        assertEquals("«Уже?  Да!»", spoken("Спроси у DeepSeek: «Уже?  Да!»").text);
        assertEquals(VoiceCommand.Tool.DEEPSEEK_REPLY, spoken("Прочитай последний ответ Димы").tool);
        assertEquals("DeepSeek", spoken("Сделай скриншот Димы").app);
        assertEquals("DeepSeek", spoken("Открой Дипсик").app);
        c = spoken("Отправь Диме файл 000-Dasha-Test-6703.pdf");
        assertEquals(VoiceCommand.Tool.DEEPSEEK_FILE, c.tool);
        assertEquals("000-Dasha-Test-6703.pdf", c.text);
        assertEquals(VoiceCommand.Tool.FILE, spoken("Пришли файл Ответ.pdf от Димы в ChatGPT").tool);
        c = spoken("Передай скриншот калькулятора Диме");
        assertEquals(VoiceCommand.Tool.DEEPSEEK_SHOT, c.tool);
        assertEquals("калькулятора", c.app);
        assertEquals("Telegram", spoken("Отправь Диме скриншот телеги").app);
        assertNull(spoken("Не отправляй Диме вопрос"));
        assertNull(spoken("Отправь Диме файл ../чужой.pdf"));
        assertNull(spoken("Отправь Диме файл"));
        assertEquals(VoiceCommand.Tool.CHAT_SEND, spoken("Отправь в чат Дима текст Привет").tool);
        VoiceText.Scan scan = new VoiceText.Scan();
        scan.observe("Phone commands. Дима", 30, 30, 1);
        scan.observe("Спроси у Димы про новости", 30, 900, 2);
        assertTrue(scan.receiptVisible());
        assertEquals(VoiceCommand.Tool.DEEPSEEK, scan.request("Даша", ID, 0, false).tool);
    }

    @Test public void speechRepairsAreLimitedToTime() {
        assertEquals(VoiceCommand.Tool.TIME, spoken("Дашка , какой который час ? Дашка, ты тут").tool);
        assertEquals(VoiceCommand.Tool.TIME, spoken("Дашка , какой который час ?\nДашка, ты тут").tool);
        assertEquals(VoiceCommand.Tool.TIME, spoken("Дашка, скажи, который сейчас час?").tool);
        assertNull(spoken("Не говори, который час? Дашка, ты тут"));
        assertNull(spoken("Отправь в телегу текст Здравствуйте\nДашка, ты тут"));
    }

    @Test public void telegaUsesSavedUnlessChatIsNamed() {
        VoiceCommand c = spoken("Дашка, отправь в телегу текст Купить молоко");
        assertEquals(VoiceCommand.Tool.SAVED, c.tool);
        assertEquals("Купить молоко", c.text);
        assertEquals("Буду в семь.", spoken("Отправь в телегу: Буду в семь.").text);
        c = spoken("Отправь в телегу в чат Семья текст Скоро буду");
        assertEquals(VoiceCommand.Tool.CHAT_SEND, c.tool);
        assertEquals("Семья", c.app);
        assertEquals("Скоро буду", c.text);
        assertEquals(VoiceCommand.Tool.TELEGRAM_REPLY, spoken("Прочитай из телеги").tool);
        assertEquals("Семья", spoken("Прочитай последнее сообщение в чате Семья в телеге").app);
        assertEquals(VoiceCommand.Tool.TELEGRAM_REPLY, spoken("Прочитай последнее сообщение из телеги").tool);
        assertEquals("Telegram", spoken("Открой телегу.").app);
        assertNull(spoken("Отправь в телегу в чат Семья"));
        assertNull(spoken("Отправь в телегу"));
        assertNull(spoken("Не отправляй в телегу пробу"));
    }

    @Test public void outgoingMessagesAreVerbatimInBothApps() {
        String body = "«Ноль четвёртое...  СЛОВО\u00a0в слово!»";
        for (String prefix : new String[] {"Спроси у Жанны ", "Передай Жанне: ", "Спроси у Gemini: ",
                "Отправь в Telegram в чат «Семья»: ", "Отправь в телегу текст ",
                "Отправь в сохранённые сообщения ", "Отправь в Избранное ", "Введи в Gemini текст "}) {
            assertEquals(prefix, body, spoken(prefix + body).text);
        }
        assertEquals("про новости", spoken("Спроси у Жанны про новости").text);
        assertEquals(VoiceCommand.Tool.GEMINI_REPLY, spoken("Прочитай ответ Жанны").tool);
        assertTrue(VoiceCommand.instructions().contains("Never ask which chat"));
        assertTrue(VoiceCommand.instructions().contains("exact dictated words"));
        assertNull(spoken("Спроси у Жанны"));
    }

    @Test public void assistantCannotStartOrRewriteAnAction() {
        VoiceText.Scan scan = new VoiceText.Scan();
        scan.observe("Жанна, открой Telegram?", 6, 150, 1);
        assertNull(scan.request("Даша", ID, 0, true));
        scan.observe("Спроси у Жанны про новости", 30, 310, 2);
        scan.observe("Жанна, какие главные новости?", 6, 500, 3);
        assertEquals("про новости", scan.request("Даша", ID, 0, true).text);
        assertNull(scan.request("Даша", ID, scan.question(), true));
        scan.observe("Не спрашивай Жанну", 30, 710, 5);
        assertNull(scan.request("Даша", ID, 0, true));
    }

    @Test public void dictatedDateFollowsTheRequestWithoutChangingItsText() {
        String words = "Двадцать первое, ноль четвёртое ... Тысяча девятьсот восемьдесят шестой";
        VoiceText.Scan scan = new VoiceText.Scan();
        scan.observe("Отправь в Телеграм дату", 30, 150, 1);
        assertNull(scan.request("Даша", ID, 0, true));
        long first = scan.question();
        scan.observe("В какой чат?", 6, 300, 2);
        scan.observe(words, 30, 400, 3);
        assertNull(scan.request("Даша", ID, first, false));
        VoiceCommand c = scan.request("Даша", ID, first, true);
        assertEquals(VoiceCommand.Tool.SAVED, c.tool);
        assertEquals(words, c.text);
        assertNull(scan.request("Даша", ID, scan.question(), true));

        scan = new VoiceText.Scan();
        scan.observe("23.04.2000", 30, 400, 3);
        scan.observe("Отправь Жанне дату.", 30, 150, 1);
        c = scan.request("Даша", ID, 0, true);
        assertEquals(VoiceCommand.Tool.GEMINI, c.tool);
        assertEquals("23.04.2000", c.text);
    }

    @Test public void unrelatedTurnCancelsDateDictation() {
        for (String other : new String[] {"Отмена", "Даша, ты тут?", "Результат Даши. Готово", "Со хранённые сообщения"}) {
            VoiceText.Scan scan = new VoiceText.Scan();
            scan.observe("Отправь в телегу дату", 30, 150, 1);
            scan.observe(other, 30, 200, 2);
            assertNull(scan.request("Даша", ID, 0, true));
            scan.observe("23 апреля", 30, 300, 3);
            assertNull(scan.request("Даша", ID, 0, true));
        }
    }
}
