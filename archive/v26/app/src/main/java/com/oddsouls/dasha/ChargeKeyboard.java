package com.oddsouls.dasha;

import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.RequiresApi;

/** Temporary keyboard with two fixed insertions. Never synthesize taps or Enter. */
@RequiresApi(34)
public final class ChargeKeyboard extends InputMethodService {
    private Object editor;
    private Button insert;
    private TextView status;
    private final Runnable update = this::onResult;

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public View onCreateInputView() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(24, 16, 24, 16);
        status = new TextView(this);
        status.setTextSize(16);
        panel.addView(status);
        insert = new Button(this);
        insert.setOnClickListener(v -> insert(false));
        panel.addView(insert);
        Button change = new Button(this);
        change.setText("Сменить клавиатуру");
        change.setOnClickListener(v -> getSystemService(InputMethodManager.class).showInputMethodPicker());
        panel.addView(change);
        return panel;
    }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        editor = new Object();
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        ChargeCaptureService.keyboardUpdate = update;
        refresh();
        insert.post(update);
    }

    @Override public void onFinishInputView(boolean finishingInput) {
        detach();
        super.onFinishInputView(finishingInput);
    }

    @Override public void onDestroy() {
        detach();
        super.onDestroy();
    }

    private void detach() {
        if (insert != null) insert.removeCallbacks(update);
        if (ChargeCaptureService.keyboardUpdate == update) ChargeCaptureService.keyboardUpdate = null;
        editor = new Object();
    }

    private boolean chat() {
        EditorInfo info = getCurrentInputEditorInfo();
        if (info == null || !"com.openai.chatgpt".equals(info.packageName)
                || (info.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false;
        int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
                && action != EditorInfo.IME_ACTION_SEND && action != EditorInfo.IME_ACTION_DONE) return false;
        int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
        return variation == InputType.TYPE_TEXT_VARIATION_NORMAL
                || variation == InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
                || variation == InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE;
    }

    private void refresh() {
        ChargeSession session = ChargeCaptureService.current;
        boolean allowed = chat() && ChargeCaptureService.unlocked(this);
        if (session != null && session.accessibility) {
            status.setText(R.string.charge_tree_keyboard);
            insert.setVisibility(View.GONE);
            return;
        }
        status.setText(!allowed ? "Доступно только в чате ChatGPT."
                : session == null ? ChargeCaptureService.lastStatus : session.status);
        insert.setVisibility(allowed && session != null ? View.VISIBLE : View.GONE);
        insert.setText(session != null && session.answer != null ? "Вставить заряд" : "Вставить запрос");
    }

    private void onResult() {
        refresh();
        ChargeSession session = ChargeCaptureService.current;
        if (session != null && session.automatic) insert(true);
    }

    private static boolean containsOnly(InputConnection connection, String expected) {
        ExtractedTextRequest request = new ExtractedTextRequest();
        request.hintMaxChars = expected.length() + 1;
        ExtractedText snapshot = connection.getExtractedText(request, 0);
        return snapshot != null && ChargeSession.exactField(expected, snapshot.text, snapshot.startOffset,
                snapshot.partialStartOffset, snapshot.selectionStart, snapshot.selectionEnd);
    }

    private void insert(boolean automatic) {
        ChargeSession session = ChargeCaptureService.current;
        long now = SystemClock.elapsedRealtime();
        if (session == null || session.accessibility || !chat() || !isInputViewShown() || !ChargeCaptureService.unlocked(this)
                || editor == null) return;
        boolean reply = session.ready(now);
        if (automatic && !(reply ? session.mayAutoInsert(now, editor) : session.claimAutoPrompt(now))) return;
        if (!reply && !session.waiting(now)) return;
        InputConnection connection = getCurrentInputConnection();
        if (connection == null || !containsOnly(connection, "")) {
            status.setText("Проверьте поле. Для вставки нужно пустое сообщение.");
            return;
        }
        String text = reply ? session.answer : session.marker.prompt();
        Object target = editor;
        int options = getCurrentInputEditorInfo().imeOptions;
        if (connection != getCurrentInputConnection() || !connection.commitText(text, 1)) {
            status.setText("Вставка недоступна. Скопируйте текст на экране теста Даши.");
            return;
        }
        if (!reply) session.arm(target);
        boolean sent = automatic && (options & EditorInfo.IME_MASK_ACTION) == EditorInfo.IME_ACTION_SEND
                && (options & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0
                && containsOnly(connection, text) && connection == getCurrentInputConnection()
                && chat() && isInputViewShown() && ChargeCaptureService.unlocked(this)
                && target == editor && SystemClock.elapsedRealtime() < session.deadline
                && connection.performEditorAction(EditorInfo.IME_ACTION_SEND);
        if (!reply) {
            session.status = sent ? "Запрошена отправка инструкции. Жду квадраты."
                    : "Отправьте инструкцию в ChatGPT и оставьте ответ на экране.";
            refresh();
            return;
        }
        ChargeCaptureService.finishTest(this, sent
                ? "Запрошена отправка заряда. Проверьте чат."
                : "Заряд вставлен. Нажмите отправку в ChatGPT.");
    }
}
