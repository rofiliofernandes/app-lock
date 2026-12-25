package app.latchkey.applock;

import android.app.job.JobParameters;
import android.app.job.JobService;

public class UpdateJob extends JobService {
    @Override public boolean onStartJob(final JobParameters p) {
        new Thread() {
            @Override public void run() {
                Updater.run(UpdateJob.this, false);
                jobFinished(p, false);
            }
        }.start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) { return true; }
}
