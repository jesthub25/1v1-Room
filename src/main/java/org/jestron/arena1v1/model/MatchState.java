package org.jestron.arena1v1.model;

public enum MatchState {
    /** Rakip bekleniyor. Kapilar acik. */
    WAITING,
    /** Iki oyuncu ayni klandan ya da dost klanlardan: mac baslamaz, sure icinde cikmalari beklenir. Kapilar acik. */
    FRIENDLY,
    /** Dovus devam ediyor. Kapilar kapali. */
    FIGHTING,
    /** Mac bitti; kazanan item topluyor veya berabere bitis bekleniyor. Kapilar hala kapali. */
    ENDING
}
