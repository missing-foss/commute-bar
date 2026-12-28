// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.function.Consumer;

/**
 * Keeps what a task throws from leaving it, an Error such as OutOfMemoryError
 * included. The plugin runs inside Kiosk Satellite's process, so what escapes on
 * a thread of the plugin's own, or in a task it posts to the main thread, ends
 * the whole app; and a scheduled task that throws is never run again. Kiosk
 * Satellite guards the calls it makes into the plugin itself.
 */
final class Guard {
    private Guard() {}

    /** Runs task, and tells report what it threw, if anything. */
    static void run(Runnable task, Consumer<Throwable> report) {
        try {
            task.run();
        } catch (Throwable failure) {
            // With no memory left even the report can fail, or the session may have ended.
            try { report.accept(failure); } catch (Throwable unsaid) {}
        }
    }
}
