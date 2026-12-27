package first.robot.mechanisms;

import static org.wpilib.units.Units.Seconds;

import java.lang.invoke.MethodHandles;
import java.util.EnumSet;
import java.util.Optional;

import org.wpilib.command3.Command;
import org.wpilib.command3.Mechanism;
import org.wpilib.command3.Scheduler;
import org.wpilib.driverstation.RobotState;
import org.wpilib.hardware.led.AddressableLED;
import org.wpilib.hardware.led.AddressableLEDBuffer;
import org.wpilib.hardware.led.AddressableLEDBufferView;
import org.wpilib.hardware.led.LEDPattern;
import org.wpilib.telemetry.Telemetry;
import org.wpilib.util.Color;

import first.robot.Constants.Alerts;
import first.robot.Constants.LEDlayout;
import first.robot.Constants.LEDlayout.LEDViewPlacement;
import first.robot.RobotContainer;
import first.robot.RobotContainer.ExamplesSelector;

/**
 * Manage the addressable LEDs as signaling mechanisms.
 *
 * <p>This is the creator and container of the LEDView mechanisms.
 *
 * <p>Buffer is not cleared (user operations may do so by turning off LEDs with BLACK).
 * 
 * <p>The design of this LED management scheme is a color-setting operation is run in one iteration
 * and the class' periodic method refreshes the buffer (views) and LEDs every iteration. Thus,
 * patterns live to be displayed after they are set. This may be ill-advised or maybe it's handy and
 * okay to use.
 * 
 * Some views are shared between two examples. That's a confusing bad idea and one has to assure
 * there aren't actually any conflicts in the usage.
 * 
 * Only one LEDView is a Mechanism with the benefits of the default command and logging of all events.
 * Other LED views could be considered Mechanisms given the simple nature of these examples but they
 * were to illustrate typical usage which the LED view being a Mechanism was not typical.
 * 
 * In deciding an LED view architecture weigh the risk of the LED view managing the real mechanism
 * vs. logging LED view actions. Very simple Telemetry has been added to LED commands to track their
 * usage and that might be a good enough answer.
 * 
 * If the LED view isn't a mechanism, then any associated default command has to be implemented in
 * the calling mechanism's default command or whatever command is running that assumes the LED view
 * default command is running.
 * 
 * <p>There is an example of methods that utilize commands to refresh the LEDs at the bottom comments.
 * This requires that the command that triggers (in some manner) the LEDPattern command must continue
 * to run as long as the display is required. The LEDPattern command as a child cannot run longer
 * than the parent command that triggered it say by schedule() or fork().
 * Default commands could be used with those commands and likely the color would be "BLACK, off".
 * 
 * <p>An example that uses only the default command and supplies a differing pattern as desired
 * for differing signals is the enable/disable. That loses the advantages of Command management
 * interrupts, however. All you see in logs is the default command and not what color (pattern) is
 * set for it at any given time. This is not a great way to accomplish this task - it's to
 * demonstrate a default command but with a trivial use.
 */

public class RobotSignals {
  
  private static final String fullClassName = MethodHandles.lookup().lookupClass().getCanonicalName();
  static
  {
    IO.println("Loading: " + fullClassName);
  }

  /**
   * Represents a supplier of LEDPattern for creating dynamic LEDPatterns.
   *
   * <p>Can't overload methods using generic interfaces parameters like Supplier so make our own
   * interface to use in overloads
   */
  @FunctionalInterface
  public interface LEDPatternSupplier {
    /**
     * Gets a result.
     *
     * @return a result
     */
    LEDPattern get();
  }

  private final Scheduler scheduler = Scheduler.getDefault();
  private final AddressableLED m_strip;
  private AddressableLEDBuffer m_bufferLED = null;
  private static int m_length = 0; // length of the buffer - last LED used + 1 for the number 0 LED
  private String[] fakeLEDs; // view LED colors in Elastic (especially good if no real LEDs)

  EnumSet<ExamplesSelector> examplesSelector;
  
  // location in the LED string is defined and reserved for all examples even if not selected to run
  public final Optional<LEDViewTop> m_top;
  public final Optional<LEDViewMain> m_main;
  public final Optional<LEDViewEnableDisable> m_enableDisable;
  public final Optional<LEDViewHistoryDemo> m_historyDemo;
  public final Optional<LEDViewAchieveHueGoal> m_achieveHueGoal;
  public final Optional<LEDViewKnightRider> m_knightRider;

  public RobotSignals(EnumSet<ExamplesSelector> examplesSelector) {

    this.examplesSelector = examplesSelector;

    // find number of LEDs used
    for(LEDViewPlacement index : LEDViewPlacement.values())
    {
      m_length = Math.max(m_length, index.last + 1); // position is zero-based; + 1 for length
    }

    m_strip = new AddressableLED(LEDlayout.addressableLedPort);
    m_strip.setLength(m_length);
    m_strip.setColorOrder(LEDlayout.colorOrder);

    m_bufferLED = new AddressableLEDBuffer(m_length); // buffer for all of the LEDs

    // Create the LEDViews of the LED buffer.
    // Some views are shared between two examples. That's a confusing bad idea and one has to
    // assure there aren't actually any conflicts in the usage.
    m_top            = examplesSelector.contains(ExamplesSelector.useAutonomousSignal) ||
                       examplesSelector.contains(ExamplesSelector.useColorWheel) ?
                          Optional.of(new LEDViewTop(LEDViewPlacement.TOP)) : Optional.empty();
    m_main           = examplesSelector.contains(ExamplesSelector.useAutonomousSignal) ||
                       examplesSelector.contains(ExamplesSelector.useIntake) ?
                          Optional.of(new LEDViewMain(LEDViewPlacement.MAIN)) : Optional.empty();
    if (examplesSelector.contains(ExamplesSelector.useEnableDisable))
    {
      m_enableDisable  = Optional.of(new LEDViewEnableDisable(LEDViewPlacement.ENABLE_DISABLE));
    }
    else
    {
      m_enableDisable  = Optional.empty();
      Alerts.ENABLE_DISABLE.set(true);    
    }
    m_historyDemo    = examplesSelector.contains(ExamplesSelector.useHistoryFSM) ?
                          Optional.of(new LEDViewHistoryDemo(LEDViewPlacement.HISTORY_DEMO)) : Optional.empty();
    m_achieveHueGoal = examplesSelector.contains(ExamplesSelector.useAchieveHueGoal) ?
                          Optional.of(new LEDViewAchieveHueGoal(LEDViewPlacement.ACHIEVE_HUE_GOAL)) : Optional.empty();
    m_knightRider    = examplesSelector.contains(ExamplesSelector.useMooreLikeFSM) ?
                          Optional.of(new LEDViewKnightRider(LEDViewPlacement.KNIGHT_RIDER)) : Optional.empty();

    scheduler.addPeriodic(this::runBeforeTheCommands);

    fakeLEDs = new String[m_bufferLED.getLength()];
  }

  /**
   * Run before commands and triggers
   */
  public void runBeforeTheCommands() {

    // run periodically to send LEDPattern changes to the views (buffer segments)
    if (m_top.isPresent()) m_top.get().setViewData();
    if (m_main.isPresent()) m_main.get().setViewData();
    if (m_enableDisable.isPresent()) m_enableDisable.get().setViewData();
    if (m_historyDemo.isPresent()) m_historyDemo.get().setViewData();
    if (m_achieveHueGoal.isPresent()) m_achieveHueGoal.get().setViewData();
    if (m_knightRider.isPresent()) m_knightRider.get().setViewData();

    // run periodically to send the complete buffer changes to the LEDs
    m_strip.setData(m_bufferLED);

    /* fake LEDs to view in Elastic if the real Systemcore hardware doesn't have an LED panel */
    m_bufferLED.forEach((LEDaddress, red, green, blue) ->
     {
        fakeLEDs[LEDaddress] = new Color(red, green, blue).toHexString();
     });
    Telemetry.log("Fake LEDs", fakeLEDs);
  }

  /** LED view resource -- a segment within the whole LED device */
  public class LEDView {

    final AddressableLEDBufferView m_view;

    // Some animated patterns assume the LEDPattern keeps running so provide that function with a
    // persistent variable that is used to refresh the view every iteration.
    LEDPatternSupplier persistentPattern = () -> LEDPattern.OFF; // initially

    LEDView(LEDViewPlacement placement) {
      m_view = m_bufferLED.createView(placement.first, placement.last);
    }

    /**
     * Put the pattern into the view
     * 
     * <p>LEDPattern is supplied so each iteration can get new data from the user of the view. That
     * is, a different pattern from a pattern generator may be set each iteration. That extends
     * beyond animated patterns with the animation all within one pattern.
     */
    void setViewData() {
      persistentPattern.get().applyTo(m_view);
    }

    /*
     * Public Commands
     */

    /*
      Both setSignal example Commands run in a single iteration to set the LEDPattern in a field
      variable used by another process to refresh the LEDView at each iteration.

      If a calling command (parent) demands that the setSignal command (child) runs continuously
      while the parent command is running, then a while loop with a yield can be added to a new
      setSignal method.

      In no case can the child command run after the parent command ends.
    */

    /**
     * Try hard not to use this COMMANDED version!
     * Put an LEDPattern into the view.
     * Dynamic changeable LEDpattern or fixed LEDPattern (as a Supplier), Command version.
     * <p>Dynamic here means the LEDPattern is changeable and not that the LEDPattern causes the LEDs
     * to change. A fixed LEDPattern can cause the LEDs to change such as BLINK and another version
     * of setSignal() may be used.
     * @param pattern
     * @param name
     * @return Command to apply pattern to LED view
     */
    public Command setSignalCmd(LEDPatternSupplier pattern, String name) {
      return
        Command.noRequirements(_ -> {
          RobotContainer.getM_commandSchedulerLog().logLEDChange();
          persistentPattern = pattern;}).named(name);
    }

    /**
     * Put an LEDPattern into the view.
     * Use this within a command. It's logged with the enclosing command's name.
     * Dynamic changeable LEDpattern or fixed LEDPattern (as a Supplier), Non-command version.
     * <p>Dynamic here means the LEDPattern is changeable and not that the LEDPattern causes the LEDs
     * to change. A fixed LEDPattern can cause the LEDs to change such as BLINK and another version
     * of setSignal() may be used.
     * @param pattern
     */
    public void setSignal(LEDPatternSupplier pattern) {
      RobotContainer.getM_commandSchedulerLog().logLEDChange();
      persistentPattern = pattern;
    }

    /**
     * Put an LEDPattern into the view.
     * Use this outside a command, for example, whenExit() or whenCanceled(). Provide a name to log.
     * Dynamic changeable LEDpattern or fixed LEDPattern (as a Supplier), Non-command version.
     * <p>Dynamic here means the LEDPattern is changeable and not that the LEDPattern causes the LEDs
     * to change. A fixed LEDPattern can cause the LEDs to change such as BLINK and another version
     * of setSignal() may be used.
     * @param pattern
     * @param name
     */
    public void setSignal(LEDPatternSupplier pattern, String name) {
      RobotContainer.getM_commandSchedulerLog().logLEDChange(name);
      persistentPattern = pattern;
    }

    /**
     * Try hard not to use this COMMANDED version!
     * Put an LEDPattern into the view.
     * Fixed LEDPattern, Command version
     * @param pattern
     * @param name
     * @return Command to apply pattern to LED view
     */
    public Command setSignalCmd(LEDPattern pattern, String name) {
      return
        Command.noRequirements(_ -> {
          RobotContainer.getM_commandSchedulerLog().logLEDChange();
          persistentPattern = () -> pattern;}).named(name);
    }

    /**
     * Put an LEDPattern into the view.
     * Use this within a command. It's logged with the enclosing command's name.
     * Fixed LEDPattern, Non-command version
     * @param pattern
     */
    public void setSignal(LEDPattern pattern) {
      setSignal(pattern, "");
    }
    /**
     * Put an LEDPattern into the view.
     * Use this outside a command, for example, whenExit() or whenCanceled(). Provide a name to log.
     * Fixed LEDPattern, Non-command version
     * @param pattern
     * @param name
     */
    public void setSignal(LEDPattern pattern, String name) {
      RobotContainer.getM_commandSchedulerLog().logLEDChange(name);
      persistentPattern = () -> pattern;
    }

  } // End LEDView


  /* Not required but these trivial classes setup the possibility of implementing Mechanism. That
     was an initial design for all LED views but for the most part that has been abandoned.
     Separate classes for each view aids sharing the common code - OOP is okay. */

  public class LEDViewTop extends LEDView
  {
    public LEDViewTop(LEDViewPlacement placement)
    {
      super(placement);
    }
  }
  
  public class LEDViewMain extends LEDView
  {
    public LEDViewMain(LEDViewPlacement placement)
    {
      super(placement);
    }
  }

  /**
   * This LEDView mechanism is not referenced elsewhere. All the logic for the display is in the
   * LEDPattern set once by the default command which is the only command that runs for this
   * LEDView. Thus, this LEDView is a resource needing the protection of the use of Mechanism.
   */
  public class LEDViewEnableDisable extends LEDView implements Mechanism
  {
    public LEDViewEnableDisable(LEDViewPlacement placement)
    {
      super(placement);
      setDefaultCommand(defaultCommand());
    }

  /**
   * Marks this mechanism as being controllable when the robot is in a disabled mode. If a mechanism
   * is not controllable, commands that require it cannot be scheduled when the robot is disabled
   * and will be canceled when the robot enters a disabled mode.
   *
   * <p>By default, mechanisms are not controllable during disabled. Override this method to return
   * {@code true} if the mechanism should be controllable during disabled modes.
   *
   * @return Whether this mechanism is controllable during disabled modes.
   */
  public boolean controllableDuringDisabled() {
    return true;
  }

  /**
   * This LEDView mechanism is not referenced elsewhere. All the logic for the display is in the
   * LEDPattern set once by this default command which is the only command that runs for this
   * LEDView. This is not an efficient way to set the pattern once - a single call to the non-
   * command method would suffice for this trivial example.
   * 
   * <p>Alternatives to a default command such as a perpetually running command or addPeriodic would
   * work but a default command is rescheduled if it fails. Again, none of this is needed for this
   * trivial example which demonstrates the default command with a pretend problem to solve.
   */
  private Command defaultCommand() {
    final LEDPattern disabled = LEDPattern.solid(Color.RED).breathe(Seconds.of(2.0));
    final LEDPattern enabled = LEDPattern.solid(Color.GREEN).breathe(Seconds.of(2.0));
    final LEDPatternSupplier enableDisableDefaultSignal = () -> RobotState.isDisabled() ? disabled : enabled;
    return
      run(coroutine -> {
            super.setSignal(enableDisableDefaultSignal); // only needed once
            coroutine.park(); // nothing to do but hangout; nothing to repeat
            // can't ever get here
          })
      .whenCanceled(() ->
            IO.println("Who canceled me (LEDViewEnableDisable LED default command)? Probably a cancelAll but I will live again immediately."))
      .named("EnableDisable LED Default");
    }
  }  
  
  public class LEDViewHistoryDemo extends LEDView
  {
    public LEDViewHistoryDemo(LEDViewPlacement placement)
    {
      super(placement);
    }
  }
  
  public class LEDViewAchieveHueGoal extends LEDView
  {
    public LEDViewAchieveHueGoal(LEDViewPlacement placement)
    {
      super(placement);
    }
  }

  public class LEDViewKnightRider extends LEDView
  {
    public LEDViewKnightRider(LEDViewPlacement placement)
    {
      super(placement);
    }
  }  
}
