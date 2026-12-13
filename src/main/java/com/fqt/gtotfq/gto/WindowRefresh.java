package com.fqt.gtotfq.gto;

import java.util.function.Consumer;

/**
 * Makes an open quest window show new texts. GTO lays out a window's texts once, when it opens, so
 * the window has to open again. The book's own "back" and "forward" (the side buttons of the mouse)
 * do this in place, at best between two frames. Should a pack update change them, the window is
 * closed and opened by its buttons, and as the last resort the whole book is opened anew; it
 * returns to the same place.
 */
final class WindowRefresh {
    /** What can be done with the book; each call takes effect a frame or more later. */
    interface Book {
        void back();
        void forward();
        /** Presses the window's own close button. */
        void close();
        boolean knowsNode();
        /** Clicks where the player opened this quest. */
        void clickNode();
        /** Opens the whole book anew, without the quest window. */
        void reopen();
    }

    /** What the window shows of the quest in question. */
    enum View { ABSENT, OLD_TEXT, NEW_TEXT }

    enum Result { WORKING, DONE, FAILED }

    private enum Step {
        BACK_AND_FORWARD(false, 150), BACK(true, 500), FORWARD(false, 500),
        CLOSE(true, 500), CLICK(false, 500), REOPEN(true, 1500), CLICK_AGAIN(false, 500);

        /** The step is done when the window is gone, not when it shows the new text. */
        private final boolean closes;
        private final long timeout;

        Step(boolean closes, long timeout) {
            this.closes = closes;
            this.timeout = timeout;
        }
    }

    private static final int MIN_FRAMES = 3;

    private final Book book;
    private final Consumer<String> log;
    private Step step;
    private long since;
    private int frames;

    WindowRefresh(Book book, Consumer<String> log, long now) {
        this.book = book;
        this.log = log;
        start(Step.BACK_AND_FORWARD, now);
    }

    /** Called after every drawn frame of the book, until it returns something else than WORKING. */
    Result advance(View view, long now) {
        frames++;
        if (!step.closes && view == View.NEW_TEXT) {
            log.accept("The quest window shows the new text after " + step);
            return Result.DONE;
        }
        // A book that has just been opened needs a few frames before it takes clicks.
        if (step.closes && view == View.ABSENT && (step != Step.REOPEN || frames >= MIN_FRAMES)) {
            return start(switch (step) {
                case BACK -> Step.FORWARD;
                case CLOSE -> Step.CLICK;
                default -> Step.CLICK_AGAIN;
            }, now);
        }
        if (frames < MIN_FRAMES || now - since <= step.timeout) return Result.WORKING;
        log.accept("The quest window is " + view + " after " + step);
        return start(switch (step) {
            case BACK_AND_FORWARD -> view == View.ABSENT ? Step.FORWARD : Step.BACK;
            case BACK -> Step.CLOSE;
            // A window that opens with the old text does so again; one that is gone may open by a click.
            case FORWARD -> view == View.ABSENT ? Step.CLICK : Step.REOPEN;
            case CLOSE, CLICK -> Step.REOPEN;
            case REOPEN, CLICK_AGAIN -> null;
        }, now);
    }

    private Result start(Step next, long now) {
        if (next == null) return Result.FAILED;
        // Never close a window that cannot be opened again: the old text is better than none.
        boolean needsNode = next.ordinal() >= Step.CLOSE.ordinal();
        if (needsNode && !book.knowsNode()) return Result.FAILED;
        step = next;
        since = now;
        frames = 0;
        switch (next) {
            case BACK_AND_FORWARD -> {
                book.back();
                book.forward();
            }
            case BACK -> book.back();
            case FORWARD -> book.forward();
            case CLOSE -> book.close();
            case CLICK, CLICK_AGAIN -> book.clickNode();
            case REOPEN -> book.reopen();
        }
        return Result.WORKING;
    }
}
