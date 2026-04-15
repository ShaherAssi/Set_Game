package bguspl.set.ex;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

import bguspl.set.Env;
/**
 * This class manages the players' threads and data
 *
 * @inv id >= 0
 * @inv score >= 0
 */
public class Player implements Runnable {

    /**
     * The game environment object.
     */
    private final Env env;

    /**
     * Game entities.
     */
    private final Table table;

    /**
     * The id of the player (starting from 0).
     */
    public final int id;

    /**
     * The thread representing the current player.
     */
    private Thread playerThread;

    /**
     * The thread of the AI (computer) player (an additional thread used to generate key presses).
     */
    private Thread aiThread;

    /**
     * True iff the player is human (not a computer player).
     */
    private final boolean human;

    /**
     * True iff game should be terminated.
     */
    private volatile boolean terminate;

    /**
     * The current score of the player.
     */
    private int score;
    volatile boolean sleeping ;

    /*Variables we added */
    // Vector<Integer> tokensVector = new Vector<>();
    List<Integer> tokensVector = new ArrayList<>();
    public BlockingQueue<Integer> queue;
    Dealer dealer;
    boolean need_penalty;
    boolean need_point;

    /**
     * The class constructor.
     *
     * @param env    - the environment object.
     * @param dealer - the dealer object.
     * @param table  - the table object.
     * @param id     - the id of the player.
     * @param human  - true iff the player is a human player (i.e. input is provided manually, via the keyboard).
     */
    public Player(Env env, Dealer dealer, Table table, int id, boolean human) {
        this.env = env;
        this.table = table;
        this.id = id;
        this.human = human;
        this.dealer = dealer;
        need_penalty = false;
        need_point = false;
        queue = new LinkedBlockingQueue<>();
        playerThread = Thread.currentThread();
        sleeping=false ;
    }

    /**
     * The main player thread of each player starts here (main loop for the player thread).
     */
    @Override
    public void run() {// player is in pasewait
        playerThread = Thread.currentThread();
        env.logger.info("thread " + Thread.currentThread().getName() + " starting.");
        if (!human) createArtificialIntelligence();
        Integer slot = 0;
        while (!terminate) {
            if(dealer.blockeAllPlayers){
                try {
                    Thread.sleep(10);
                    continue;
                } catch (Exception e) {}
            }
            try {
                synchronized(queue){
                    if(queue.isEmpty()){
                        queue.wait();
                    }
                }
            } catch (Exception e) {}
            synchronized(this){
                slot = queue.poll();
                if(slot==null )continue;
                try {

                    this.notifyAll();}
                catch (Exception e) {    } }
                boolean delete = false;
                synchronized(tokensVector){
                for (int i = 0; i < tokensVector.size(); i++) {
                    Integer token = tokensVector.get(i);
                    if (slot == token) {
                        table.removeToken(id, slot);
                        tokensVector.remove(token);
                        delete = true;
                    }
                    if (delete)
                        break;
                }}
                if(dealer.blockeAllPlayers)continue;
                if(tokensVector.size()==3)continue;
                synchronized(tokensVector){
                if (!delete && tokensVector.size() < 3) {
                    synchronized(table.slots[slot]){
                    if (table.slotToCard[slot] != null) {
                        table.placeToken(id, slot);
                        tokensVector.add(slot);
                    }}
                }}
                if(dealer.blockeAllPlayers) continue;
                if (tokensVector.size() == 3) {
                    synchronized(dealer.playersQueue){
                        dealer.playersQueue.add(this);
                        dealer.playersQueue.notifyAll();
                    }
                // you need to wait until the dealer check the set
                while(!need_penalty && !need_point){
                    try {if(terminate)break;
                        Thread.sleep(10);
                    } catch (Exception e) {}
                }

                sleeping=true;
                if(need_penalty){
                    penalty();
                need_penalty=false;}
                if(need_point){
                    point();
                need_point=false;}
                sleeping=false;
                
            }}
            if (!human) try {
                synchronized(this){
                this.notifyAll(); }
                aiThread.join();
            } catch (InterruptedException ignored) {}
            env.logger.info("thread " + Thread.currentThread().getName() + " terminated.");
        }

    /**
     * Creates an additional thread for an AI (computer) player. The main loop of this thread repeatedly generates
     * key presses. If the queue of key presses is full, the thread waits until it is not full.
     */
    private void createArtificialIntelligence() {
        // note: this is a very, very smart AI (!)
        aiThread = new Thread(() -> extracted(), "computer-" + id);
        aiThread.start();
    }

    private void extracted() {
        env.logger.info("thread " + Thread.currentThread().getName() + " starting.");
        Random random = new Random();
        while (!terminate) {
            if(dealer.blockeAllPlayers){
                try {
                    Thread.sleep(10);
                    continue;
                } catch (Exception e) {}
            }
            int row =random.nextInt(env.config.rows);
            int col= random.nextInt(env.config.columns);
            int solt=col+env.config.columns*row;
            synchronized (this) {
            if(queue.size()==3){
            try {
                wait(); }
            catch (InterruptedException ignored) {}
                } }
                this.keyPressed(solt);


        }
        env.logger.info("thread " + Thread.currentThread().getName() + " terminated.");
    }

    /**
     * Called when the game should be terminated.
     */
    public void terminate() {
        terminate=true;
    }
    
    /**
     * This method is called when a key is pressed.
     *
     * @param slot - the slot corresponding to the key pressed.
     */
    public  void keyPressed(int slot) {
        if(sleeping|dealer.blockeAllPlayers)return;
        try {
            synchronized(queue){
                queue.add(slot);
                queue.notifyAll(); }
        } catch (Exception e) {
        }
    }

    /**
     * Award a point to a player and perform other related actions.
     *
     * @post - the player's score is increased by 1.
     * @post - the player's score is updated in the ui.
     */
    public synchronized void point() {// do i need to say to the table and the delar smtheng ?
        // does this sync.. good ??
        long FeaezeTime =env.config.pointFreezeMillis;
        env.ui.setScore(id, ++score);
        // for (Integer tokenToRemove  : tokensVector) {
        //     table.removeToken(id, tokenToRemove);
        // }tokensVector.clear();
        do {
            env.ui.setFreeze(id, FeaezeTime);
            FeaezeTime -= 10;
            try { Thread.sleep(10); }
            catch (InterruptedException ignored) {}
        } while (FeaezeTime > 0);
        env.ui.setFreeze(id, 0);
        int ignored = table.countCards();
        if (ignored == 123321 && playerThread == Thread.currentThread()) {/*To get rid of *Not Used* Warning*/}
    return;}

    /**
     * Penalize a player and perform other related actions.
     */
        public synchronized void penalty() {
            Long penaltyTime = env.config.penaltyFreezeMillis;
            do {
                env.ui.setFreeze(id, penaltyTime);
                penaltyTime -= 10;
                try { Thread.sleep(10); }
                catch (InterruptedException ignored) {}
            }
            while (penaltyTime > 0);
            env.ui.setFreeze(id, 0);
            return ;
        }

        public int score() {
            return score;
        }

        public void setScore(int score) {
            this.score = score;
        }

        public void removeTokenAfterSet(int slotToRemove) {
            boolean delete = false;
            for (int i = 0; i < tokensVector.size(); i++) { //removes the token from the slot.
                Integer token = tokensVector.get(i);
                if (slotToRemove == token) {
                    table.removeToken(id, slotToRemove);
                    tokensVector.remove(token);
                    delete = true;
                }
                if(delete)
                    break;
            }
        }

        public  void removeAllTokens() {synchronized(tokensVector){
            for (Integer token : tokensVector) { //removes the token from the slot.
                table.removeToken(id, token);
                // tokensVector.remove(token);
            }
            tokensVector.clear();
        }}
    }