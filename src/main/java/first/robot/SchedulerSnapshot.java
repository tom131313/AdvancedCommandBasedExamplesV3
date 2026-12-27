/* unpack the scheduler log message into a record */
package first.robot;
import java.util.ArrayList;
import java.util.List;
import org.wpilib.command3.proto.ProtobufCommands.ProtobufCommand;
import org.wpilib.command3.proto.ProtobufCommands.ProtobufScheduler;

public class SchedulerSnapshot {
  public record CommandState(
      int id,
      Integer parentId,        // null for top-level commands
      String name,
      int priority,
      List<String> requirements,
      Double lastTimeMs,       // null if not running
      Double totalTimeMs,      // null if not running
      Boolean isDefault) {}    // null if not reported

  public final List<CommandState> queued = new ArrayList<>();
  public final List<CommandState> running = new ArrayList<>();
  public double lastTimeMs;

  public static void unpackInto(SchedulerSnapshot out, ProtobufScheduler msg) {
    out.queued.clear();
    for (ProtobufCommand command : msg.getQueuedCommands()) {
      out.queued.add(toState(command));
    }

    out.running.clear();
    for (ProtobufCommand command : msg.getRunningCommands()) {
      out.running.add(toState(command));
    }

    out.lastTimeMs = msg.getLastTimeMs();
  }

  private static CommandState toState(ProtobufCommand msg) {
    List<String> requirements = new ArrayList<>();
    for (var mechanism : msg.getRequirements()) {
      requirements.add(mechanism.getName());
    }

    return new CommandState(
        msg.getId(),
        msg.hasParentId() ? msg.getParentId() : null,
        msg.getName(),
        msg.getPriority(),
        List.copyOf(requirements),
        msg.hasLastTimeMs() ? msg.getLastTimeMs() : null,
        msg.hasTotalTimeMs() ? msg.getTotalTimeMs() : null,
        msg.hasIsDefaultCommand() ? msg.getIsDefaultCommand() : null);
  }
}
