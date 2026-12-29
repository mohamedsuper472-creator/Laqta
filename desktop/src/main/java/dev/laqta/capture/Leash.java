package dev.laqta.capture;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Platform;
import com.sun.jna.Pointer;
import dev.laqta.core.Log;

/** Makes Windows end the encoder when Laqta itself ends in any way. It would go on recording the screen alone otherwise. */
final class Leash {
    /** Windows closes this when the program is gone, and with it everything that was added. */
    private static Pointer job;

    private Leash() {}

    static synchronized void add(Process process) {
        if (!Platform.isWindows()) return;
        try {
            if (job == null) job = create();
            // Allowed to end it and to put it in a job.
            Pointer handle = kernel("OpenProcess").invokePointer(new Object[]{0x0101, 0, (int) process.pid()});
            if (handle == null) throw new IllegalStateException("The encoder cannot be opened");
            boolean added = kernel("AssignProcessToJobObject").invokeInt(new Object[]{job, handle}) != 0;
            kernel("CloseHandle").invokeInt(new Object[]{handle});
            if (!added) throw new IllegalStateException("The encoder cannot be added");
        } catch (Throwable error) {
            Log.info("The encoder is not tied to Laqta: {}", error);
        }
    }

    private static Pointer create() {
        Pointer made = kernel("CreateJobObjectW").invokePointer(new Object[]{Pointer.NULL, Pointer.NULL});
        // JOBOBJECT_EXTENDED_LIMIT_INFORMATION with only JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE.
        Memory limits = new Memory(144);
        limits.clear();
        limits.setInt(16, 0x2000);
        if (made == null || kernel("SetInformationJobObject").invokeInt(new Object[]{made, 9, limits, (int) limits.size()}) == 0) throw new IllegalStateException("No job");
        return made;
    }

    private static Function kernel(String name) { return Function.getFunction("kernel32", name, Function.ALT_CONVENTION); }
}
