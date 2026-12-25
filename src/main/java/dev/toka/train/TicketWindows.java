package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerFormRespondedEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.form.response.FormResponseModal;
import cn.nukkit.form.window.FormWindowModal;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** The question before a purchase. It is answered true on confirm only; cancel, closing and leaving answer false. */
final class TicketWindows implements Listener {
    private record Question(int id, CompletableFuture<Boolean> answer) {}

    private final Map<UUID, Question> open = new HashMap<>();

    /** Asks the player; a question still open is answered false first. */
    CompletableFuture<Boolean> ask(Player player, String title, String content, String yes, String no) {
        drop(player.getUniqueId());
        var answer = new CompletableFuture<Boolean>();
        int id = player.showFormWindow(new FormWindowModal(title, content, yes, no));
        if (id < 0) answer.complete(false);
        else open.put(player.getUniqueId(), new Question(id, answer));
        return answer;
    }

    @EventHandler public void onAnswer(PlayerFormRespondedEvent event) {
        Question question = open.get(event.getPlayer().getUniqueId());
        if (question == null || question.id() != event.getFormID()) return;
        // Removed before anything is done with it: a second answer to the same window finds nothing.
        open.remove(event.getPlayer().getUniqueId());
        question.answer().complete(!event.wasClosed() && event.getResponse() instanceof FormResponseModal response
                && response.getClickedButtonId() == 0);
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) {
        drop(event.getPlayer().getUniqueId());
    }

    private void drop(UUID player) {
        Question question = open.remove(player);
        if (question != null) question.answer().complete(false);
    }
}
