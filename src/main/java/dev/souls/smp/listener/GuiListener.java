package dev.souls.smp.listener;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

import dev.souls.smp.ui.LeaderboardGui;

public final class GuiListener implements Listener {
    private final LeaderboardGui leaderboard;

    public GuiListener(LeaderboardGui leaderboard) {
        this.leaderboard = leaderboard;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        leaderboard.handleClick(event);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        leaderboard.handleDrag(event);
    }
}
