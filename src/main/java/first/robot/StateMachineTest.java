package first.robot;

import java.util.function.BooleanSupplier;

import org.wpilib.command3.Command;
import org.wpilib.command3.Scheduler;
import org.wpilib.command3.StateMachine;
import org.wpilib.command3.StateMachine.State;
import org.wpilib.command3.Trigger;
import org.wpilib.framework.RobotBase;
import org.wpilib.hardware.discrete.DigitalInput;
import org.wpilib.simulation.DIOSim;

/**
 * Yet Another StateMachine Test
 * <p>uses digital inputs 0, 1, and 2 for some state changes
 * <p>usage:
 * <pre><code>
 * Scheduler.getDefault().schedule(StateMachineTest.testFSM());
 * 
 * First, Set inputs 1 and 2 to low. Input 0 may be set to low here or later.
 * Set input 0 to low then high to stop the infinite loop in state5.
 * Reset input 0 to low then set to high to stop the infinite loop in state6.
 * 
 * Set input 1 to high to stop infinite loop in 5 or 6 and go to 7
 * 
 * Set input 2 to high to stop the StateMachine from any state (especially 5 or 6)
 * </code></pre>
 */

public class StateMachineTest {

    static DigitalInput diSwitchStates = new DigitalInput(0);
    static DigitalInput diQuitUnlimited = new DigitalInput(1);
    static DigitalInput diExit = new DigitalInput(2);

    // If the transitions' conditions of consecutive states simultaneously evaluate to TRUE, the
    // states subsequent to the first will transition out immediately executing only their ENTER and
    // EXIT runnables. This is normal, good behavior of an FSM. If a one-shot condition per iteration
    // is desired, that coding is an example shown below. That is similar to a ceiling fan pull-chain
    // or a momentary push-button switch which require a reset for the next iteration before another
    // state change.

    // Note that the StateMachine has no massaging of conditions like Triggers do. A Trigger could be
    // used for a condition if that behavior is desired as in the example below.

    /* Create a one-shot push-button type trigger for use in successive state changes 5 and 6.
      Note that in some situations it may be hard to impossible to know which check of the trigger
      is first such that all others are suppressed. In this state machine we know what state and
      thus what transitions will be checked first. */
    // original, actual trigger for the state change (but not yet a one-shot per iteration)
    static Trigger oneShotFor5and6Basis = new Trigger(() -> diSwitchStates.get()).risingEdge();
    // flag to indicate if the one-shot has not been triggered yet on this scheduler iteration
    static public boolean oneShotFor5and6Ready = true; // initial value set; addPeriodic resets the rest of the iterations
    // establish the reset for the one-shot on every scheduler iteration
    // (note that Scheduler addPeriodic and the underlying sideload are scoped so be careful with their use)
    // (Robot addPeriodic is global and not the one used here)
    static {Scheduler.getDefault().addPeriodic(() -> oneShotFor5and6Ready = true);}
    // the one-shot per iteration trigger as a supplier
    static BooleanSupplier oneShotFor5and6 = () -> {
            var value = oneShotFor5and6Basis.getAsBoolean() && oneShotFor5and6Ready; // initially triggered or not
            if (value) oneShotFor5and6Ready = false; // trigger can't be used again this iteration since actuated
            // just checking the "push-button" doesn't prevent it from being used later in this
            // iteration if the trigger didn't actually fire
            // this assumes the Basis trigger could change in the middle of this iteration
            // That may be impossible with the current scheduler and no other scheduler or event loops running
            return value;};

    public static Command testFSM() {

        // Force the initial simulation state to false (low) otherwise initial state wouldn't start.
        // Real hardware will exhibit the same behavior but at least you can control the state of the
        // switches before initiating the command.
         if (RobotBase.isSimulation()) {
            DIOSim diSwitchSimInitialization = new DIOSim(diSwitchStates);
            diSwitchSimInitialization.setValue(false);
            DIOSim diQuitUnlimitedSimInitialization = new DIOSim(diQuitUnlimited);
            diQuitUnlimitedSimInitialization.setValue(false);
            DIOSim diExitSimInitialization  = new DIOSim(diExit);
            diExitSimInitialization.setValue(false);
        }

        StateMachine tester = new StateMachine("test machine");

        State state1 = tester.addState(testCommand("command1"));
        State state2 = tester.addState(testCommand("command2"));
        State state3 = tester.addState(testCommand("command3"));
        State state4 = tester.addState(testCommand("command4"));
        State state5 = tester.addState(testCommand("unlimited5"));
        State state6 = tester.addState(testCommand("unlimited6"));
        State state7 = tester.addState(testCommand("command7"));

        state1.switchTo(state2).whenComplete();
        state2.switchTo(state3).whenComplete();
        state3.switchTo(state4).whenComplete();
        state4.switchTo(state5).whenComplete();
        state4.switchTo(state7).whenCompleteAnd(() -> false); // same as this transition doesn't exist. if no other transition for this state, then StateMachine stops as usual otherwise uses other transition
        // state4.switchTo(state7).whenCompleteAnd(() -> true); // overrides other transition if any and behaves like whenComplete()
        state5.switchTo(state6).when(oneShotFor5and6);
        state6.switchTo(state7).when(oneShotFor5and6);
        state7.exitStateMachine().whenComplete();

        // set up identical transitions to a state from selected states
        tester.switchFromAny(state5, state6).to(state7).when(() -> diQuitUnlimited.get());

        // Set up identical exit transitions from all states
        tester.switchFromAny().toExitStateMachine().when(() -> diExit.get());

        tester.setInitialState(state1);

        return /* tester; */
          /**
           * This is a wrapper for this StateMachine so we can check initial conditions and indicate
           * when the command completes.
           */
          Command.noRequirements(coroutine ->
            {
              if (diSwitchStates.get() || diQuitUnlimited.get() || diExit.get())
              {
                IO.println("StateMachineTest will skip states real fast with channels " +
                  diSwitchStates.getChannel() + ", " + diQuitUnlimited.getChannel() + " or " + 
                  diExit.getChannel() + " set to true/high");
              }
              coroutine.await(tester); // run the state machine
            })
            .whenExited(() -> IO.println("StateMachineTest command completed"))
            .named("StateMachineTest Wrapper");
    }

    /**
     * Something to do
     * @param name for unique id and processing
     * @return the command
     */
    private static Command testCommand(String name) {
      return 
        Command.noRequirements(coroutine -> {
          int count = 0;
          IO.println(name + " " + count + " initialize");
          while(count < 4 || name.startsWith("unlimited")) {
            ++count;
            IO.println(name + " " + count);
            coroutine.yield();
          }
          IO.println(name + " " + count + " end");            
        }
        ).named("testFSM " + name);
    }
}