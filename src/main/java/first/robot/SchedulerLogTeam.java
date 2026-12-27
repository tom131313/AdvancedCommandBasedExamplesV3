/* log the scheduler log message*/
package first.robot;

import org.wpilib.command3.proto.ProtobufCommands.ProtobufScheduler;
import org.wpilib.datalog.DataLog;
import org.wpilib.datalog.StringLogEntry;
import org.wpilib.networktables.GenericEntry;
import org.wpilib.networktables.NetworkTableInstance;
import org.wpilib.networktables.Topic;
import org.wpilib.system.DataLogManager;

import us.hebi.quickbuf.InvalidProtocolBufferException;

public class SchedulerLogTeam {
    private static NetworkTableInstance nt = NetworkTableInstance.getDefault();
    private static Topic schedulerTopic = null;
    private static GenericEntry schedulerEntry = null;
    private static DataLog dl = DataLogManager.getLog();
    private static StringLogEntry stringLog = new StringLogEntry(dl, "scheduler team");
 
    public SchedulerLogTeam(){}

        public static void schedulerLogEntry()
        {
            if (schedulerTopic == null) // first time switch; topic wasn't ready until now
            {
            schedulerTopic = nt.getTopic("/Telemetry/Robot/scheduler");
            schedulerEntry = schedulerTopic.getGenericEntry();
            }
                var schedulerEntryData = schedulerEntry.getRaw(new byte[]{0});
                var snapshot = new SchedulerSnapshot();
                try {// parseFrom throws an IOException subclass on bad data, so catch or declare it.
                    SchedulerSnapshot.unpackInto(snapshot, ProtobufScheduler.parseFrom(schedulerEntryData));
                } catch (InvalidProtocolBufferException e) {
                    e.printStackTrace();
                }
                stringLog.append(
                    "snapshot queued " + snapshot.queued +
                    " snapshot running " + snapshot.running +
                    " snapshot last time " + snapshot.lastTimeMs);

                // IO.println("snapshot queued " + snapshot.queued);
                // IO.println("snapshot running " + snapshot.running);
                // IO.println("snapshot last time " + snapshot.lastTimeMs);
        }
}
