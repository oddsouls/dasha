package com.oddsouls.dasha;

/** The button only delegates control. Only sensor transitions affect the display. */
final class VoiceControl {
    private boolean pocket;
    private boolean delegated;
    private boolean needsSetup;

    boolean pocket() { return pocket; }
    boolean delegated() { return delegated; }

    boolean enabled(boolean maskVisible) {
        return pocket ? maskVisible : delegated;
    }

    enum Check { IDLE, READ, RECOVER }

    static Check check(boolean automatic, boolean chatVisible, boolean voice) {
        if (chatVisible && voice) return Check.READ;
        return automatic ? Check.RECOVER : Check.IDLE;
    }

    static boolean initialDelegate(boolean launch, boolean alreadyChosen) {
        return launch && !alreadyChosen;
    }

    void delegate() {
        if (pocket || delegated) return;
        delegated = true;
        needsSetup = true;
    }

    void takeBack() {
        delegated = false;
        if (!pocket) needsSetup = false;
    }

    void setPocket(boolean active) {
        if (active == pocket) return;
        pocket = active;
        delegated = false;
        needsSetup = active;
    }

    void disconnected() {
        needsSetup = pocket || delegated;
    }

    boolean beginSession(boolean maskVisible) {
        if (!needsSetup || !enabled(maskVisible)) return false;
        needsSetup = false;
        return true;
    }
}
