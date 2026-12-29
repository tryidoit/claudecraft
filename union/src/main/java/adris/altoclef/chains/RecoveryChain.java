package adris.altoclef.chains;

import adris.altoclef.AltoClef;
import adris.altoclef.tasksystem.Task;
import adris.altoclef.tasksystem.TaskRunner;

/** Borrows the body for a short anti-stuck move; the user task resumes afterwards with its state. */
public class RecoveryChain extends SingleTaskChain {
    private long until;

    public RecoveryChain(TaskRunner runner) {
        super(runner);
    }

    public void recover(Task task, int seconds) {
        setTask(task);
        until = System.currentTimeMillis() + seconds * 1000L;
    }

    @Override
    public float getPriority() {
        if (mainTask == null) return Float.NEGATIVE_INFINITY;
        if (System.currentTimeMillis() > until || mainTask.isActive() && mainTask.isFinished()) {
            setTask(null);
            return Float.NEGATIVE_INFINITY;
        }
        return 57;
    }

    @Override
    protected void onTaskFinish(AltoClef mod) {
        setTask(null);
    }

    @Override
    public String getName() {
        return "Recovery";
    }
}
