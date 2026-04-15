package bguspl.set.ex;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import bguspl.set.Env;

/**
 * This class manages the dealer's threads and data
 */
public class Dealer implements Runnable {

    /**
     * The game environment object.
     */
    private final Env env;

    /**
     * Game entities.
     */
    private final Table table;
    private final Player[] players;

    /**
     * The list of card ids that are left in the dealer's deck.
     */
    private final List<Integer> deck;

    /**
     * True iff game should be terminated.
     */
    private volatile boolean terminate;

    /**
     * The time when the dealer needs to reshuffle the deck due to turn timeout.
     */
    private long reshuffleTime = Long.MAX_VALUE;

    /* Variables i added */
    Long timer; // timer for the game.
    Long startTime; // helper for clock thread.
    Thread clock;
    public BlockingQueue<Player> playersQueue;
    volatile boolean blockeAllPlayers;
    volatile boolean outOfLoop;
    public Thread[] playerThreads;
    volatile boolean dealingCard;


    public Dealer(Env env, Table table, Player[] players) {
        this.env = env;
        this.table = table;
        this.players = players;
        deck = IntStream.range(0, env.config.deckSize).boxed().collect(Collectors.toList());
        timer = 0L;
        reshuffleTime = System.currentTimeMillis() + env.config.turnTimeoutMillis;
        clock = new Thread(() -> {clock();});
        playersQueue = new LinkedBlockingQueue<Player>();
        blockeAllPlayers = true;
        outOfLoop = false;
        dealingCard = true;
    }

    /**
     * The dealer thread starts here (main loop for the dealer thread).
     */
    @Override
    public void run() {
        playerThreads = new Thread[env.config.players];
        for (int i = 0; i < env.config.players; i++) {
            Player player = players[i];
            playerThreads[i] = new Thread(player);
            playerThreads[i].start();
        }

        env.logger.info("thread " + Thread.currentThread().getName() + " starting.");
        if (!shouldFinish()) {
            env.ui.setCountdown(env.config.turnTimeoutMillis, false);
            clock.start();
        }

        while (!shouldFinish()) {
            placeCardsOnTable();
            blockeAllPlayers = false;
            timerLoop();
            updateTimerDisplay(false);
            removeAllCardsFromTable();
            if (env.util.findSets(deck, 1).size() == 0) {
                terminate();
            }
        }
        announceWinners();
        for (int i = playerThreads.length - 1; i >= 0; i--) {
            try {
                playerThreads[i].join();
            } catch (InterruptedException e) {
                e.printStackTrace();
            }
        }
        env.logger.info("thread " + Thread.currentThread().getName() + " terminated.");
    }


    /**
     * The inner loop of the dealer thread that runs as long as the countdown did
     * not time out.
     */
    private void timerLoop() {
        while (!terminate && System.currentTimeMillis() < reshuffleTime) {
            outOfLoop = false;
            sleepUntilWokenOrTimeout();
            removeCardsFromTable();
            placeCardsOnTable();
        }
        outOfLoop = true;
    }

    /**
     * Called when the game should be terminated.
     */
    public void terminate() {
        terminate = true;
        for (int i = env.config.players - 1; i >= 0; i--) {
            players[i].terminate();
            synchronized(players[i].queue){
                players[i].queue.notifyAll();

            }
        } synchronized(playersQueue){
        playersQueue.notifyAll();
        }
    }

    /**
     * Check if the game should be terminated or the game end conditions are met.
     *
     * @return true iff the game should be finished.
     */
    private boolean shouldFinish() {
        return terminate;
    }

    /**
     * Checks cards should be removed from the table and removes them.
     */
    private  void  removeCardsFromTable() {
        Player player = playersQueue.poll();
        if (player == null) {
            return;
        }
        List<Integer> playerDeck = new ArrayList<>();
        for (int i = 0; i < env.config.tableSize; i++) {
            if (table.tokensForPlayers[player.id][i] == true) {
                playerDeck.add(table.slotToCard[i]); // fill playerDeck with the 3 cards that the player put tokens on.
            }
        }
        boolean isSet = isSet(playerDeck); // checks if the cards that the player choose are a set.
        if (isSet) { // if they are a set, remove the card from the table.
            dealingCard = true;
            blockeAllPlayers = true;
            for (int cardId : playerDeck) {
                synchronized(table.slots[table.cardToSlot[cardId]]){
                int slotToRemove = table.cardToSlot[cardId];
                for (Player allPlayers : players) {
                    allPlayers.removeTokenAfterSet(slotToRemove);
                }
                env.ui.removeTokens(slotToRemove);
                table.removeCard(slotToRemove);
            }}
            player.need_point = true;
            updateTimerDisplay(true);
        }
        else { player.need_penalty = true;} }

    /**
     * Check if any cards can be removed from the deck and placed on the table.
     */
    private  void placeCardsOnTable() {
        for (int i = 0; i < table.slotToCard.length; i++) {
            if (table.slotToCard[i] == null) {
                dealingCard = true;
                if(deck.isEmpty())continue;
                Integer card = deck.get(new Random().nextInt(deck.size()));
                table.placeCard(card, i);
                deck.remove(card);
            }
        }
        if (timer < env.config.turnTimeoutMillis) {
            blockeAllPlayers = false;
        }
        dealingCard = false;
    }

    /**
     * Sleep for a fixed amount of time or until the thread is awakened for some
     * purpose.
     */
    private void sleepUntilWokenOrTimeout() {
        synchronized(playersQueue){
            if(playersQueue.isEmpty()){
                try {
                    playersQueue.wait();
                } catch (Exception e) {
                }
            }
        }
    }

    /**
     * Reset and/or update the countdown and the countdown display.
     */
    private void updateTimerDisplay(boolean reset) {
        if (reset) {
            reshuffleTime = System.currentTimeMillis() + env.config.turnTimeoutMillis;
            timer = 0L;
            startTime = System.currentTimeMillis();
        }
    }

    /**
     * Returns all the cards from the table to the deck.
     */
    private  void  removeAllCardsFromTable() {
        dealingCard = true;
        for (Player player : players) {
            player.removeAllTokens();
        }
        for (Integer card : table.slotToCard) {
            if(card != null){
                Integer slot = table.cardToSlot[card];
                for (Player player : players) {
                    table.removeToken(player.id, slot);
                }
                table.removeCard(slot);
                deck.add(card);
            }
        }
    }

    /**
     * Check who is/are the winner/s and displays them.
     */
    private void announceWinners() {
        int maxScore = 0;
        int numberOfWinners = 0;
        for (Player player : players) { // count the max score.
            if (player.score() > maxScore) {
                maxScore = player.score();
            }
        }
        for (Player player : players) { // count the number of player with max score.
            if (player.score() == maxScore) {
                numberOfWinners++;
            }
        }
        int[] winningPlayers = new int[numberOfWinners];
        int index = 0;
        for (Player player : players) { // add all the players with max score to winningPlayers array.
            if (player.score() == maxScore) {
                winningPlayers[index] = player.id;
                index++;
            }
        }
        env.ui.announceWinner(winningPlayers); //ez
    }

    /* Functions i added */
    public boolean isSet(List<Integer> playerDeck) {
        List<int[]> sets = env.util.findSets(playerDeck, 1);
        return sets.size() == 1;
    }


    public void resetTimerForClock() {
        if (!shouldFinish()) {
            synchronized(playersQueue) {
                playersQueue.notifyAll();
            }
            try {
                while (!outOfLoop) {
                    Thread.sleep(10);
                }
            } catch (Exception e) {}
            updateTimerDisplay(true);
        }
        else {
            synchronized(playersQueue) {
                playersQueue.notifyAll();
            }
        }
    }

    public void clock() {
        startTime = System.currentTimeMillis();
        while (timer <= env.config.turnTimeoutMillis && !terminate) {
            if (dealingCard) {
                updateTimerDisplay(true);
                continue;
            }
            long elapsedTime = System.currentTimeMillis() - startTime;
            if (elapsedTime < env.config.turnTimeoutMillis - env.config.turnTimeoutWarningMillis) {
                env.ui.setCountdown(env.config.turnTimeoutMillis - elapsedTime + 999, false);
            } else {
                if (env.config.turnTimeoutMillis - elapsedTime <= 0) { //to prevent -0.01
                    env.ui.setCountdown(0, true);
                }
                else {
                    env.ui.setCountdown(env.config.turnTimeoutMillis - elapsedTime, true);
                }                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {}
            }
            if (elapsedTime >= env.config.turnTimeoutMillis - 10) {
                blockeAllPlayers = true;
                if (timer == 0L) {
                    blockeAllPlayers = false;
                }
            }
    
            if (elapsedTime >= env.config.turnTimeoutMillis) {
                env.ui.setCountdown(0, true);
                resetTimerForClock();
            }
    
            if (timer < env.config.turnTimeoutMillis) {
                timer += 10;
            }
    }
    }
}