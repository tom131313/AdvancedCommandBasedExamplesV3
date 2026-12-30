package first.robot;

import java.lang.invoke.MethodHandles;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;

import org.wpilib.command3.Command;
import org.wpilib.command3.Scheduler;
import org.wpilib.command3.Scheduler.ScheduleResult;
import org.wpilib.command3.SchedulerEvent;
import org.wpilib.command3.proto.ProtobufCommands.ProtobufScheduler;
import org.wpilib.driverstation.DriverStation;
import org.wpilib.networktables.GenericEntry;
import org.wpilib.networktables.NetworkTable;
import org.wpilib.networktables.NetworkTableInstance;
import org.wpilib.networktables.StringEntry;
import org.wpilib.networktables.Topic;
import org.wpilib.system.DataLogManager;
import org.wpilib.system.RobotController;
import org.wpilib.util.Alert;
import org.wpilib.util.WPIUtilJNI;

import us.hebi.quickbuf.InvalidProtocolBufferException;

/**
 * Log Command Scheduler actions for command events of scheduled, mounted, yielded, completed,
 *  completed with error, canceled, and interrupted.
 * 
 * This class also logs the Scheduler log from the ProtoBuf. This is redundant to the standard
 *  scheduler log except the DataLog Tool won't unpack the Protobuf compressed schema (not implemented)
 *  despite it being documented in the WPILib Telemetry documentation. So this class formats the
 *  compressed data as text and throws the text into the datalog so DataLog Tool can handle it. It's
 *  a lot of text so the print to console isn't preformed for these messages. This version of the
 *  scheduler log must be polled to get output. Also, the log to the useDataLog must be set true.
 * 
 * <p>Note that there are other datalog options available besides this class and the logging of these
 *  command scheduler event may be in addition to other logging options.
 * <p>This class along with other datalog features could be used this way:
 *
<pre><code>

class Robot:
    private final Scheduler scheduler = Scheduler.getDefault();
    private final RobotContainer robotContainer = new RobotContainer(this);

    //private final ProtobufLogEntry<Scheduler> schedulerLog =
    //  ProtobufLogEntry.create(DataLogManager.getLog(), "Scheduler", Scheduler.proto);

    // Start recording to data log
    DataLogManager.start();

    // Record DS control and joystick data.
    // Change to `false` to not record joystick data.
    DriverStation.startDataLog(DataLogManager.getLog(), true);

    // periodically:
    //schedulerLog.append(scheduler); // dumps info to NT but DataLog Tool shows &ltinvalid&gt (not implemented)
    RobotContainer.getM_commandSchedulerLog().schedulerLogEntry();

    class RobotContainer:
    // this is configuration code that could be put in a config file
    //Choices Of Destinations of Command Logging
    // public static EnumSet<LogsSelector> logsSelector =
    //     EnumSet.allOf(LogsSelector.class);
    // OR PICK WHICH INDIVIDUALS TO USE comment out the unwanted ones
    public static EnumSet<LogsSelector> logsSelector =
        EnumSet.of(
                // LogsSelector.useConsole,
                LogsSelector.useDataLog
        );
    // OR PICK NONE
    // public static EnumSet<LogsSelector> logsSelector = EnumSet.noneOf(LogsSelector.class);
    // end configuration code

    private CommandSchedulerLog commandSchedulerLog = new CommandSchedulerLog(logsSelector);
</code></pre>
 */
public class CommandSchedulerLog 
{
    private static final String m_fullClassName = MethodHandles.lookup().lookupClass().getCanonicalName();
    static
    {
        IO.println("Loading: " + m_fullClassName);
    }

    public enum LogsSelector
    {
        useConsole, useDataLog
    };

    private static final Alert COMMAND_LOGGING_OFF = new Alert("Log Commands", "1",
     "No Command Logging Selected", Alert.Level.LOW);
    private static final Alert MOUNTED_ERROR = new Alert("Log Commands", "2",
     "", Alert.Level.HIGH);

    private final Scheduler scheduler = Scheduler.getDefault();
    private final long programStartTime = WPIUtilJNI.getProgramStartTime();
    private EnumSet<LogsSelector> m_logsSelector;
    private final HashMap<Command, Integer> m_currentCommands = new HashMap<Command, Integer>();
    private final NetworkTable m_ntTeam;
    private final NetworkTableInstance m_nt;
    private final StringEntry m_scheduledCommandLogEntry;
    private final StringEntry m_mountedCommandLogEntry;
    private final StringEntry m_yieldedCommandLogEntry;
    private final StringEntry m_completedCommandLogEntry;
    private final StringEntry m_completedWithErrorCommandLogEntry;
    private final StringEntry m_canceledCommandLogEntry;
    private final StringEntry m_interruptedCommandLogEntry;
    private final StringEntry m_forkFailuresCommandLogEntry;
    private final StringEntry m_changedLEDLogEntry;
    private final StringEntry m_schedulerCommandLogEntrygLog;

    public boolean logEnabled = true; // quick disconnect
    
    private static Topic schedulerTopic = null;
    private static GenericEntry schedulerEntry = null;

    /**
     * Command Event Loggers
     * 
     * <p>Set the command scheduler to log all the command events.
     * 
     * <p>Log to the Console/Terminal or the WPILib DataLog.
     * 
     * <p>If using DataLog tool, the recording is via NT so tell NT to send EVERYTHING to the DataLog.
     * Run DataLog tool to retrieve log from roboRIO and convert the log to a csv table that may be
     * viewed nicely in Excel.
     * 
     * <p>Note the comment in mount and yield logging that only the first time is logged unless changed.
     * 
     * <p>Note the time displayed is nanoseconds since the program started. Other clocks used
     * throughout robot programs may not be offset by the program start time and may reflect the
     * robot start time or clock time.
     * 
     * @param logsSelector
     */ 
    CommandSchedulerLog(EnumSet<LogsSelector> logsSelector)
    {
        m_logsSelector = logsSelector;

        // DataLog via NT so establish NT and the connection to DataLog
        if (m_logsSelector.contains(LogsSelector.useDataLog)) {
            DataLogManager.logNetworkTables(true); // CAUTION - this puts all NT to the DataLog
        }

        final String networkTableName = "Team";
        m_nt = NetworkTableInstance.getDefault();
        m_ntTeam = m_nt.getTable(networkTableName);

        m_scheduledCommandLogEntry = m_ntTeam.getStringTopic("Commands/scheduled").getEntry("");
        m_mountedCommandLogEntry = m_ntTeam.getStringTopic("Commands/mounted").getEntry("");
        m_yieldedCommandLogEntry = m_ntTeam.getStringTopic("Commands/yielded").getEntry("");
        m_completedCommandLogEntry = m_ntTeam.getStringTopic("Commands/completed").getEntry("");
        m_completedWithErrorCommandLogEntry = m_ntTeam.getStringTopic("Commands/completedWithError").getEntry("");
        m_canceledCommandLogEntry = m_ntTeam.getStringTopic("Commands/canceled").getEntry("");
        m_interruptedCommandLogEntry = m_ntTeam.getStringTopic("Commands/interrupted").getEntry("");
        m_forkFailuresCommandLogEntry = m_ntTeam.getStringTopic("Commands/forkFailures").getEntry("");
        m_schedulerCommandLogEntrygLog = m_ntTeam.getStringTopic("Commands/scheduler").getEntry("");
        m_changedLEDLogEntry = m_ntTeam.getStringTopic("Commands/changedLED").getEntry("");
       
        // Start recording to data log
        DataLogManager.start();

        // Record DS control and joystick data.
        // Change to `false` to not record joystick data.
        DriverStation.startDataLog(DataLogManager.getLog(), true);

        configureCommandLogs();

        // essemntially simialar to the polled version so don't run this
        // schedulerLogEntryListenerCallback();
    }

    /**
     * A command was queued to run
     * 
     * <p>If the command is scheduled before this case is instantiated, this callback doesn't happen
     * and mounted will throw an exception since the scheduled key is missing. Mounted has logic to
     * accommodate that case.
     * 
     * <p>Datalog doesn't update the log timestamp if new data has the same value as previous data.
     * This isn't particularly concerning for mounted and yielded but for others it could be
     * significant for troubleshooting. So a timestamp is added to the text to make it unique. For
     * number of runs it's assumed that rarely will the number of runs be identical for two
     * consecutive entries.
     * 
     * @param cmd
     * @param time
     */
    public void logCommandScheduled(Command cmd, long time)
    {
        time-= programStartTime;

        // IO.println(time + " Scheduled " + cmd.name());

        Command key = cmd;
        String requirements = cmd.requirements().stream()
            .map(mechanism -> mechanism.getClass().getSimpleName())
            .collect(Collectors.joining(", ", "{", "}"));

        if (m_logsSelector.contains(LogsSelector.useConsole)) {
            IO.println(time + " " + cmd.name() + "[" + scheduler.runId(cmd) + "] scheduled requiring " + requirements);                    

        }
        if (m_logsSelector.contains(LogsSelector.useDataLog)) {
            m_scheduledCommandLogEntry.set(key.name() + " at " + time + " " + requirements);                    
        } 

        m_currentCommands.put(key, 0);
    }

    /**
     * A command was mounted - started or resumed - by the scheduler
     * 
     * <p>This can generate a lot of events so logging is suppressed except for the first
     * occurrence. Total count is logged at command end.
     * 
     * <p>Recompile without the if/else to get all logged.
     * @param cmd
     * @param time
     */
    public void logCommandMounted(Command cmd, long time)
    {
        time-= programStartTime;

        // IO.println(time + " Mounted " + cmd.name());
        // m_currentCommands.forEach((cmdKey, cmdCount) -> IO.println("Mounted " + cmdKey + " " + cmdCount));

        Command key = cmd;

        Integer keyRuns = m_currentCommands.get(key);
        if (keyRuns == null)
        {
            MOUNTED_ERROR.setText("Mounted Error - likely command " + key +
                                    " was scheduled before instantiating CommandSchedulerLog. Making approximate fix.");
            MOUNTED_ERROR.set(true);
            logCommandScheduled(cmd, time); // assume the scheduled log wasn't run but can be now for reasonable fix
            keyRuns = m_currentCommands.get(key);
        }

        if (keyRuns == 0) // suppress all but first
        {
            if (m_logsSelector.contains(LogsSelector.useConsole)) {
                IO.println(time + " " + cmd.name() + "[" + scheduler.runId(cmd) + "] mounted");                        
            }
            if (m_logsSelector.contains(LogsSelector.useDataLog)) {
                m_mountedCommandLogEntry.set(key.name());             
            }
        }

        m_currentCommands.put(key, m_currentCommands.get(key) + 1);
    }

    /**
     * A command paused with Coroutine.yield()
     * 
     * <p>Log only the yield after the command was first mounted
     * @param cmd
     * @param time
     */
    public void logCommandYielded(Command cmd, long time)
    {
        time-= programStartTime;

        // IO.println(time + " Yielded " + cmd.name());

        Command key = cmd;

        if (m_currentCommands.getOrDefault(key, 0) == 1) // suppress all but first
        {
            if (m_logsSelector.contains(LogsSelector.useConsole)) {
                IO.println(time + " " + cmd.name() + "[" + scheduler.runId(cmd) + "] yielded");                        
            }
            if (m_logsSelector.contains(LogsSelector.useDataLog)) {
                m_yieldedCommandLogEntry.set(key.name());             
            }
        }
    }

    /**
     * A command successfully completed
     * @param cmd
     * @param time
     */
    public void logCommandCompleted(Command cmd, long time)
    {
        time-= programStartTime;

        // IO.println(time + " Completed " + cmd.name());

        Command key = cmd;
        String runs = " after " + m_currentCommands.getOrDefault(key, 0) + " runs";

        if (m_logsSelector.contains(LogsSelector.useConsole)) {
            IO.println(time + " " + cmd.name() + "[" + scheduler.runId(cmd) + "] completed" + runs);                    
        }
        if (m_logsSelector.contains(LogsSelector.useDataLog)) {
            m_completedCommandLogEntry.set(key.name() + runs + " at " + time);
        } 

        m_currentCommands.remove(key);
    }

    /**
     * A command encountered an unhandled exception
     * @param cmd
     * @param exception
     * @param time
     */
    public void logCommandCompletedWithError(Command cmd, Throwable exception, long time)
    {
        time-= programStartTime;

        // IO.println(time + " Completed With Error " + cmd.name() + " exception " + exception);

        Command key = cmd;
        String runs = " after " + m_currentCommands.getOrDefault(key, 0) + " runs";

        if (m_logsSelector.contains(LogsSelector.useConsole)) {
            IO.println(time + " " + cmd.name() + "[" + scheduler.runId(cmd) + "] completed " + runs + " with error " + exception.getMessage() + " at " + time);                    
        }
        if (m_logsSelector.contains(LogsSelector.useDataLog)) {
            m_completedWithErrorCommandLogEntry.set(key.name() + runs + "with error " + exception.getMessage());                    
        } 

        m_currentCommands.remove(key);
    }

    /**
     * A command was canceled (various causes)
     * @param cmd
     * @param time
     */
    public void logCommandCanceled(Command cmd, long time)
    {
        time-= programStartTime;

        // IO.println(time + " Canceled" + cmd.name());

        Command key = cmd;
        String runs = " after " + m_currentCommands.getOrDefault(key, 0) + " runs";

        if (m_logsSelector.contains(LogsSelector.useConsole)) {
            IO.println(time + " " + cmd.name() + "[" + scheduler.runId(cmd) + "] canceled" + runs);                    
        }
        if (m_logsSelector.contains(LogsSelector.useDataLog)) {
            m_canceledCommandLogEntry.set(key.name() + runs + " at " + time);                    
        } 

        m_currentCommands.remove(key);
    }

    /**
     * A command was interrupted by another
     * @param cmd
     * @param byCmd
     * @param time
     */
    public void logCommandInterrupted(Command cmd, Command byCmd, long time)
    {
        time-= programStartTime;

        // IO.println(time + " Interrupted " + cmd.name()  + " by " + byCmd.name());

        Command key = cmd;
        String interrupter = " interrupted by command " + byCmd.name() + "[" + scheduler.runId(cmd) + "]";

        if (m_logsSelector.contains(LogsSelector.useConsole)) {
            IO.println(time + " " + cmd.name() + "[" + scheduler.runId(cmd) + "]" + interrupter);                    
        }
        if (m_logsSelector.contains(LogsSelector.useDataLog)) {
            m_interruptedCommandLogEntry.set(key.name() + interrupter + " at " + time);                    
        } 
    }

    public void logCommandForkFailures(Command cmd, List<ScheduleResult.Failure> failures, long time)
    {
        time-= programStartTime;

        // IO.println(time + " Fork Failures by " + cmd.name());

        Command key = cmd;

        String forkFailures = failures.stream()
            .map(failure -> failure.command().name())
            .collect(Collectors.joining(", ", "{", "}"));

        if (m_logsSelector.contains(LogsSelector.useConsole)) {
            IO.println(time + " " + cmd.name() + "[" + scheduler.runId(cmd) + "] failed to fork " + forkFailures);                    
        }
        if (m_logsSelector.contains(LogsSelector.useDataLog)) {
            m_forkFailuresCommandLogEntry.set(key.name() + " at " + time + " " + forkFailures);
        } 
    }

    private String cmdNamePrevious = "";
    private String cmdRequirementsPrevious = "";
    private int cmdNameCountRepeats = 0;
    /**
     * Log LED pattern change
     * <p>
     * Suppress logging of repeating sequence of names. Log first and last occurrence with total
     * count when name changes.
     * <p>
     * No great way to suppress repeats. This is a small attempt.
     * <p>
     * Output lags by one unique command execution - that could be significantly delayed or missed
     * entirely if at the end of a log session.
     * @param name name given if the log entry didn't from from within a command which is named
     */
    public void logLEDChange(String... name)
    {
        String cmdName;
        String cmdRequirements;
        Command cmd = scheduler.currentCommand();
        if (cmd == null) // example problematic situation: command whenExit() is no longer in the command
        {
            cmdRequirements = "{not in a command}";
            if (name.length > 0)
            {
                cmdName = name[0];
            }
            else
            {
                cmdName = "-please name this LED action-";
            }
        }
        else
        {
            cmdRequirements = cmd.requirements().stream()
                .map(mechanism -> mechanism.getClass().getSimpleName())
                .collect(Collectors.joining(", ", "{", "}"));
            cmdName = cmd.name();
        }
        
        if (cmdName != cmdNamePrevious)
        {
            // log last occurrence of previous with total
            if (m_logsSelector.contains(LogsSelector.useConsole)) {
                IO.println("previously " + cmdNamePrevious + " |LED pattern| changed " + cmdNameCountRepeats + " times " + cmdRequirementsPrevious);                    
            }
            if (m_logsSelector.contains(LogsSelector.useDataLog)) {
                m_changedLEDLogEntry.set("previously " + cmdNamePrevious + " |LED pattern| changed " + cmdNameCountRepeats + " times " + cmdRequirementsPrevious);
            }
            cmdNamePrevious = cmdName;
            cmdRequirementsPrevious = cmdRequirements;
            cmdNameCountRepeats = 1;

            long time = RobotController.getTime() - programStartTime;

            // IO.println(time + " LED pattern changed by " + cmdName);

            // log first occurrence of current
            if (m_logsSelector.contains(LogsSelector.useConsole)) {
                IO.println(time + " " + cmdName + " |LED pattern| changed " + cmdRequirements);                    
            }
            if (m_logsSelector.contains(LogsSelector.useDataLog)) {
                m_changedLEDLogEntry.set(cmdName + " |LED pattern| changed at " + time + " " + cmdRequirements);
            }
        }
        else
        {
            cmdNameCountRepeats++;
        } 
    }

    /**
     * Configure Command logging to Console/Terminal or DataLog
     */
    private void configureCommandLogs()
    {
        if (m_logsSelector.contains(LogsSelector.useConsole) ||
            m_logsSelector.contains(LogsSelector.useDataLog)) {
            scheduler.addEventListener( // Can (optionally) generate a lot of output
                event -> {
                try { // no known exceptions; this is for the unknown 'cuz stuff happens
                if (logEnabled)
                {
                    // examples of debug logging and suppressing huge excess output so the good stuff is easier to find
                    // IO.println("[SchedulerEvent] " + event); // trivial logging to console; it works and is complete but many Mounted and Yielded
                    // if (event.toString().contains("Achieve Hue Display")) return; // suppress unneeded command data
                    switch (event) { // a smarter formatting to hold down excess output
                        case SchedulerEvent.Scheduled(var cmd, var time) -> logCommandScheduled(cmd, time);
                        case SchedulerEvent.Mounted(var cmd, var time) -> logCommandMounted(cmd, time);
                        case SchedulerEvent.Yielded(var cmd, var time) -> logCommandYielded(cmd, time);
                        case SchedulerEvent.Completed(var cmd, var time) -> logCommandCompleted(cmd, time);
                        case SchedulerEvent.CompletedWithError(var cmd, var exception, var time) -> logCommandCompletedWithError(cmd, exception, time);
                        case SchedulerEvent.Canceled(var cmd, var time) -> logCommandCanceled(cmd, time);
                        case SchedulerEvent.Interrupted(var cmd, var byCmd, var time) -> logCommandInterrupted(cmd, byCmd, time);
                        case SchedulerEvent.ForkFailure(var cmd, var failures, var time) -> logCommandForkFailures(cmd, failures, time);
                    }
                }
                } catch (Exception e)
                {
                    e.printStackTrace();
                    logEnabled = false; // some error so stop the logging
                    IO.println("ERROR STOPPED COMMAND LOGGING");
                }
                }
            );
        }
        else {
            COMMAND_LOGGING_OFF.set(true);
        }
    }

    // Essentially similar to the polled version below
    // /**
    //  * Create text format of the ProtoBuf SCheduler log
    //  */
    // public void schedulerLogEntryListenerCallback()
    // {
    // NetworkTable table = m_nt.getTable("/Telemetry/Robot");
    //     table.addListener(
    //     "scheduler",
    //     EnumSet.of(NetworkTableEvent.Kind.VALUE_ALL),
    //     // (tablex, key, event) -> {
    //     //   byte[] value = event.valueData.value.getRaw();
    //     //   // value.getValue() returns the underlying Java Object (e.g., String, String[], etc.)
    //     //   System.out.println("Updated " + key + " value: " + Arrays.toString(value));
    //     // });
    //     (_, _, event) -> {
    //         var schedulerEntryData = event.valueData.value.getRaw();
    //         //   System.out.println(Arrays.toString(schedulerEntryData));
    //         var snapshot = new SchedulerSnapshot();
    //         try {// parseFrom throws an IOException subclass on bad data, so catch or declare it.
    //             SchedulerSnapshot.unpackInto(snapshot, ProtobufScheduler.parseFrom(schedulerEntryData));
    //         } catch (InvalidProtocolBufferException e) {
    //             e.printStackTrace();
    //         }
    //         // IO.println(
    //         //     "queued " + snapshot.queued +
    //         //     " running " + snapshot.running +
    //         //     " last time " + snapshot.lastTimeMs);
    //         m_schedulerCommandLogEntrygLog.set(
    //             "queued " + snapshot.queued +
    //             " running " + snapshot.running +
    //             " last time " + snapshot.lastTimeMs);
    //         });
    // }

    /**
     * Create text format of the ProtoBuf SCheduler log
     * 
     * This method must be polled as opposed to the other logging methods that are event driven.
     * <p>Thus, this Scheduler logging can be supressed by not polling it, logEnabled = false, or
     * not selecting useDataLog. There won't be any lopg to format as next if the Scheduler log is
     * not created as described above or in the WPILib telemetry documentation.
     */
    public void schedulerLogEntry()
    {
        // options to suppress logging even if polled
        if (!logEnabled ||  !m_logsSelector.contains(LogsSelector.useDataLog))
        {
            return;
        }

        // This method usually runs before the Scheduler log is ready
        if (schedulerTopic == null) // "first" time switch; topic wasn't ready yet
        {
            schedulerTopic = m_nt.getTopic("/Telemetry/Robot/scheduler");
            if (schedulerTopic == null)
            {
                return;
            }
        }
        if (schedulerEntry == null) // should be ready now but check to make sure
        {
            schedulerEntry = schedulerTopic.getGenericEntry();
            if (schedulerEntry == null)
            {
                return;
            }
        }
        var schedulerEntryData = schedulerEntry.getRaw(new byte[]{0});
        var snapshot = new SchedulerSnapshot();
        
        // parseFrom throws an exception on bad data, so catch or declare it.
        try { 
            SchedulerSnapshot.unpackInto(snapshot, ProtobufScheduler.parseFrom(schedulerEntryData));
        } catch (InvalidProtocolBufferException e) {
            e.printStackTrace();
        }
        m_schedulerCommandLogEntrygLog.set(
            "queued " + snapshot.queued +
            " running " + snapshot.running +
            " last time " + snapshot.lastTimeMs);
    }
}
/*
When the default command is bumped out,
the execution sequence is yield, interrupt, whenCanceled, cancel.
When the interrupter ends somehow and there isn't another command for the requirements,
then the default command is scheduled and mounted to run.
If the default command ends normally (likely that shouldn't happen), it is immediately
scheduled again.
*/
/*
import edu.wpi.first.networktables.NetworkTable;
import edu.wpi.first.networktables.NetworkTableEvent;
import edu.wpi.first.networktables.NetworkTableInstance;
import edu.wpi.first.networktables.NetworkTableType;
import edu.wpi.first.networktables.NetworkTableValue;
import java.util.Arrays;
import java.util.EnumSet;

public class SchedulerTelemetryListener {
  private final int listenerHandle;
  private final NetworkTable robotTable;

  public SchedulerTelemetryListener() {
    NetworkTableInstance inst = NetworkTableInstance.getDefault();
    robotTable = inst.getTable("/Telemetry/Robot");

    listenerHandle = robotTable.addListener(
        "scheduler",
        EnumSet.of(NetworkTableEvent.Kind.kValueAll),
        (table, key, event) -> {
          NetworkTableValue value = event.valueData.value;
          NetworkTableType ntType = value.getType();
          Object rawObj = value.getValue();

          System.out.println("Key: " + key);
          System.out.println("NT Type: " + ntType); // e.g., kString, kStringArray, kRaw
          System.out.println("Java Class: " + (rawObj != null ? rawObj.getClass().getSimpleName() : "null"));
          System.out.println("Value: " + formatValue(value));
        });
  }

  // Helper to cleanly print arrays or raw bytes instead of memory addresses
  private String formatValue(NetworkTableValue value) {
    return switch (value.getType()) {
      case kBooleanArray -> Arrays.toString(value.getBooleanArray());
      case kDoubleArray -> Arrays.toString(value.getDoubleArray());
      case kFloatArray -> Arrays.toString(value.getFloatArray());
      case kIntegerArray -> Arrays.toString(value.getIntegerArray());
      case kStringArray -> Arrays.toString(value.getStringArray());
      case kRaw -> "byte[" + value.getRaw().length + "] " + Arrays.toString(value.getRaw());
      default -> String.valueOf(value.getValue());
    };
  }

  public void stop() {
    robotTable.removeListener(listenerHandle);
  }
}
*/