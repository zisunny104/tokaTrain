package dev.toka.train;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import static org.junit.Assert.*;

public class TicketTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    /** A wallet that charges and pays back once per operation, like tokaEconomy. */
    private static final class Bank implements TicketOffice.Payments {
        long balance = 100;
        final Map<String, Long> charged = new HashMap<>();
        final List<String> refunded = new ArrayList<>();
        CompletableFuture<String> answer;

        @Override public CompletionStage<String> charge(UUID player, String currency, long price, String operation) {
            if (balance < price) return CompletableFuture.completedFuture("INSUFFICIENT_FUNDS");
            if (charged.putIfAbsent(operation, price) == null) balance -= price;
            return answer != null ? answer : CompletableFuture.completedFuture("OK");
        }

        @Override public CompletionStage<String> refund(UUID player, String operation) {
            if (!charged.containsKey(operation)) return CompletableFuture.completedFuture(TicketOffice.NOT_CHARGED);
            if (!refunded.contains(operation)) {
                refunded.add(operation);
                balance += charged.get(operation);
            }
            return CompletableFuture.completedFuture("OK");
        }
    }

    private final Bank bank = new Bank();
    private final UUID player = UUID.randomUUID();
    private final long[] now = {1_000};
    private int operation;
    private Path file;
    private TicketStore store;

    @Before public void open() throws IOException {
        file = folder.getRoot().toPath().resolve("tickets.yml");
        store = new TicketStore(file);
        store.load();
    }

    private TicketOffice office(TicketStore tickets) {
        return new TicketOffice(tickets, bank, Runnable::run, () -> now[0], () -> "op" + ++operation, line -> {});
    }

    private static TicketOffice.Outcome of(CompletionStage<TicketOffice.Outcome> stage) {
        return stage.toCompletableFuture().join();
    }

    private TicketStore restarted() throws IOException {
        var again = new TicketStore(file);
        again.load();
        return again;
    }

    @Test public void aPaidTicketSurvivesARestartAndIsNotChargedAgain() throws IOException {
        assertEquals(TicketOffice.Outcome.BOUGHT, of(office(store).buy(player, "money", 5, 100, 3)));
        TicketStore again = restarted();
        office(again).recover();
        assertEquals(95, bank.balance);
        assertEquals(1, again.count(player, now[0]));
        assertTrue(again.pending().isEmpty());
    }

    @Test public void aSecondClickWhileThePaymentRunsIsRefused() {
        bank.answer = new CompletableFuture<>();
        TicketOffice office = office(store);
        var first = office.buy(player, "money", 5, 100, 3);
        assertEquals(TicketOffice.Outcome.BUSY, of(office.buy(player, "money", 5, 100, 3)));
        office.recover();
        assertTrue("A running purchase is not paid back", bank.refunded.isEmpty());
        bank.answer.complete("OK");
        assertEquals(TicketOffice.Outcome.BOUGHT, of(first));
        assertEquals(95, bank.balance);
        assertEquals(1, store.count(player, now[0]));
    }

    @Test public void aStopBetweenPaymentAndSavingPaysBackOnce() throws IOException {
        bank.answer = new CompletableFuture<>();
        office(store).buy(player, "money", 5, 100, 3);
        TicketStore again = restarted();
        assertEquals(1, again.pending().size());
        TicketOffice later = office(again);
        later.recover();
        later.recover();
        assertEquals(100, bank.balance);
        assertEquals(0, again.count(player, now[0]));
        assertTrue(restarted().pending().isEmpty());
    }

    @Test public void aTicketThatCannotBeSavedIsPaidBack() throws IOException {
        bank.answer = new CompletableFuture<>();
        var buying = office(store).buy(player, "money", 5, 100, 3);
        // A folder with something in it, where the file should be, makes every write fail.
        Files.delete(file);
        Files.createDirectories(file.resolve("blocked"));
        bank.answer.complete("OK");
        assertEquals(TicketOffice.Outcome.REFUNDED, of(buying));
        assertEquals(100, bank.balance);
        assertEquals(0, store.count(player, now[0]));
    }

    @Test public void anUnclearPaymentIsSettledLater() {
        bank.answer = CompletableFuture.failedFuture(new IllegalStateException("disk"));
        TicketOffice office = office(store);
        assertEquals(TicketOffice.Outcome.UNSETTLED, of(office.buy(player, "money", 5, 100, 3)));
        office.recover();
        assertEquals(100, bank.balance);
        assertTrue(store.pending().isEmpty());
    }

    @Test public void noMoneyNoTicketAndAtMostSoMany() {
        TicketOffice office = office(store);
        assertEquals(TicketOffice.Outcome.NO_MONEY, of(office.buy(player, "money", 500, 100, 3)));
        assertTrue(store.pending().isEmpty());
        assertEquals(TicketOffice.Outcome.BOUGHT, of(office.buy(player, "money", 5, 100, 1)));
        assertEquals(TicketOffice.Outcome.TOO_MANY, of(office.buy(player, "money", 5, 100, 1)));
        assertEquals(95, bank.balance);
    }

    @Test public void theTicketRunningOutFirstIsUsedAndOldOnesDoNotCount() throws IOException {
        TicketOffice office = office(store);
        of(office.buy(player, "money", 5, 1_000, 5));
        of(office.buy(player, "money", 5, 100, 5));
        assertEquals(2, store.count(player, now[0]));
        assertEquals(1, store.use(player, now[0]));
        now[0] = 1_500;
        assertEquals(1, restarted().count(player, now[0]));
        assertEquals(0, store.use(player, now[0]));
        assertEquals(-1, store.use(player, now[0]));
    }

    @Test public void aBrokenFileSellsNothingAndStays() throws IOException {
        Files.writeString(file, "tickets: [");
        var broken = new TicketStore(file);
        assertThrows(IOException.class, broken::load);
        assertEquals(TicketOffice.Outcome.FAILED, of(office(broken).buy(player, "money", 5, 100, 3)));
        assertEquals("tickets: [", Files.readString(file));
        assertEquals(100, bank.balance);
    }

    @Test public void onlyTheMissingReceiptMeansNothingWasCharged() {
        assertTrue(Wallet.noReceipt(new java.util.concurrent.CompletionException(
                new IllegalArgumentException("No matching withdrawal receipt"))));
        assertFalse(Wallet.noReceipt(new IllegalStateException("disk")));
    }
}
