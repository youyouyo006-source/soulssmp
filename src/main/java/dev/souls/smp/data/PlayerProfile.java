package dev.souls.smp.data;

import java.util.UUID;

public final class PlayerProfile {
    private final UUID uuid;
    private String name;
    private int souls;
    private boolean eliminated;
    private String previousGameMode;
    private boolean pendingGameModeRestore;
    private String ability;

    public PlayerProfile(UUID uuid, String name, int souls) {
        this.uuid = uuid;
        this.name = name;
        this.souls = souls;
    }

    public UUID getUuid() {
        return uuid;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public int getSouls() {
        return souls;
    }

    public void setSouls(int souls) {
        this.souls = souls;
    }

    public boolean isEliminated() {
        return eliminated;
    }

    public void setEliminated(boolean eliminated) {
        this.eliminated = eliminated;
    }

    public String getPreviousGameMode() {
        return previousGameMode;
    }

    public void setPreviousGameMode(String previousGameMode) {
        this.previousGameMode = previousGameMode;
    }

    public boolean isPendingGameModeRestore() {
        return pendingGameModeRestore;
    }

    public void setPendingGameModeRestore(boolean pendingGameModeRestore) {
        this.pendingGameModeRestore = pendingGameModeRestore;
    }

    public String getAbility() {
        return ability;
    }

    public void setAbility(String ability) {
        this.ability = ability;
    }
}
