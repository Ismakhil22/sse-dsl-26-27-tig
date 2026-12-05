package io.github.mosser.arduinoml.externals.antlr;

import io.github.mosser.arduinoml.externals.antlr.grammar.ArduinomlBaseListener;
import io.github.mosser.arduinoml.externals.antlr.grammar.ArduinomlParser;

import io.github.mosser.arduinoml.kernel.App;
import io.github.mosser.arduinoml.kernel.behavioral.SignalAction;
import io.github.mosser.arduinoml.kernel.behavioral.ConstMessage;
import io.github.mosser.arduinoml.kernel.behavioral.CompositeMessage;
import io.github.mosser.arduinoml.kernel.behavioral.Message;
import io.github.mosser.arduinoml.kernel.behavioral.StringAction;
import io.github.mosser.arduinoml.kernel.structural.DisplayLCD;
import io.github.mosser.arduinoml.kernel.structural.LCDPins;
import io.github.mosser.arduinoml.kernel.behavioral.transition.SignalTransition;
import io.github.mosser.arduinoml.kernel.behavioral.SinglePinBrickMessage;
import io.github.mosser.arduinoml.kernel.behavioral.State;

import io.github.mosser.arduinoml.kernel.structural.Actuator;
import io.github.mosser.arduinoml.kernel.structural.Brick;
import io.github.mosser.arduinoml.kernel.structural.SinglePinBrick;
import io.github.mosser.arduinoml.kernel.structural.SIGNAL;
import io.github.mosser.arduinoml.kernel.structural.Sensor;
import org.antlr.v4.runtime.Token;

import io.github.mosser.arduinoml.kernel.behavioral.condition.Condition;
import io.github.mosser.arduinoml.kernel.behavioral.condition.SignalCondition;
import io.github.mosser.arduinoml.kernel.behavioral.condition.NotCondition;
import io.github.mosser.arduinoml.kernel.behavioral.condition.Binary.AndCondition;
import io.github.mosser.arduinoml.kernel.behavioral.condition.Binary.OrCondition;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ModelBuilder extends ArduinomlBaseListener {

    /********************
     ** Business Logic **
     ********************/

    private App theApp = null;
    private boolean built = false;
    private String initialStateName;

    public App retrieve() {
        if (built) { return theApp; }
        throw new RuntimeException("Cannot retrieve a model that was not created!");
    }

    /*******************
     ** Symbol tables **
     *******************/

    private Map<String, Sensor>   sensors   = new HashMap<>();
    private Map<String, Actuator> actuators = new HashMap<>();
    private Map<String, State>    states  = new HashMap<>();
    private Map<String, Binding>  bindings  = new HashMap<>();
    private final Map<String, DisplayLCD> displays = new HashMap<>();
    private StringAction currentLCDAction = null;

    private class Binding { // used to support state resolution for transitions
        String to; // name of the next state, as its instance might not have been compiled yet
        Condition condition;
    }

    private State currentState = null;

    /**************************
     ** Listening mechanisms **
     **************************/

    @Override
    public void enterRoot(ArduinomlParser.RootContext ctx) {
        built = false;
        theApp = new App();
        sensors.clear();
        actuators.clear();
        states.clear();
        bindings.clear();
        displays.clear();
    }

    @Override public void exitRoot(ArduinomlParser.RootContext ctx) {
        State initial = states.get(initialStateName);
        if (initial == null) {
            throw new IllegalArgumentException("Expected State named " + initialStateName);
        }

        Map<Integer, String> pinOwners = new HashMap<>();
        Map<String, Brick> namedBricks = new HashMap<>();
        for (Brick brick : theApp.getBricks()) {
            if (namedBricks.putIfAbsent(brick.getName(), brick) != null) {
                throw new IllegalArgumentException("Duplicate brick " + brick.getName());
            }
            int[] usedPins;
            if (brick instanceof DisplayLCD) {
                LCDPins pins = ((DisplayLCD) brick).getLcdPins();
                usedPins = new int[] {pins.getRs(), pins.getRw(), pins.getEnable(),
                        pins.getD4(), pins.getD5(), pins.getD6(), pins.getD7()};
            } else {
                usedPins = new int[] {((SinglePinBrick) brick).getPin()};
            }
            for (int pin : usedPins) {
                String owner = pinOwners.putIfAbsent(pin, brick.getName());
                if (owner != null) {
                    throw new IllegalArgumentException("Pin " + pin + " is already used by " + owner);
                }
            }
        }

        // Resolving states in transitions
        bindings.forEach((key, binding) ->  {
            SignalTransition t = new SignalTransition();

            t.setCondition(binding.condition);
            State destination = states.get(binding.to);
            if (destination == null) {
                throw new IllegalArgumentException("Expected State named " + binding.to);
            }
            t.setNext(destination);
            states.get(key).setTransition(t);
        });

        theApp.setInitial(initial);
        this.built = true;
    }

    @Override
    public void enterDeclaration(ArduinomlParser.DeclarationContext ctx) {

        theApp.setName(ctx.name.getText());
        initialStateName = ctx.initial.getText();
    }

    @Override
    public void enterSensor(ArduinomlParser.SensorContext ctx) {
        Sensor sensor = new Sensor();
        sensor.setName(ctx.location().id.getText());
        sensor.setPin(Integer.parseInt(ctx.location().port.getText()));
        this.theApp.getBricks().add(sensor);
        sensors.put(sensor.getName(), sensor);
    }

    @Override
    public void enterActuator(ArduinomlParser.ActuatorContext ctx) {
        Actuator actuator = new Actuator();
        actuator.setName(ctx.location().id.getText());
        actuator.setPin(Integer.parseInt(ctx.location().port.getText()));
        this.theApp.getBricks().add(actuator);
        actuators.put(actuator.getName(), actuator);
    }

    @Override
    public void enterLcd(ArduinomlParser.LcdContext ctx) {
        DisplayLCD lcd = new DisplayLCD();
        lcd.setName(ctx.name.getText());

        LCDPins pins = lcd.getLcdPins();
        ArduinomlParser.LcdPinsContext wiring = ctx.lcdPins();
        if (wiring != null) {
            pins.setRs(Integer.parseInt(wiring.rs.getText()));
            if (wiring.rw != null) {
                pins.setRw(Integer.parseInt(wiring.rw.getText()));
            }
            pins.setEnable(Integer.parseInt(wiring.enable.getText()));
            pins.setD4(Integer.parseInt(wiring.d4.getText()));
            pins.setD5(Integer.parseInt(wiring.d5.getText()));
            pins.setD6(Integer.parseInt(wiring.d6.getText()));
            pins.setD7(Integer.parseInt(wiring.d7.getText()));
        }
        if (ctx.columns != null) {
            int columns = Integer.parseInt(ctx.columns.getText());
            int rows = Integer.parseInt(ctx.rows.getText());
            if (columns < 1 || columns > 255 || rows < 1 || rows > 255) {
                throw new IllegalArgumentException("LCD dimensions must be between 1 and 255");
            }
            lcd.setColumns(columns);
            lcd.setRows(rows);
        }

        theApp.getBricks().add(lcd);
        displays.put(lcd.getName(), lcd);
    }

    @Override
    public void exitLcdAction(ArduinomlParser.LcdActionContext ctx) {
        List<Message> parts = ((CompositeMessage) currentLCDAction.getMessage()).getParts();
        if (parts.size() == 1) {
            currentLCDAction.setMessage(parts.get(0));
        }
        int columns = currentLCDAction.getLcdScreen().getColumns();
        if (currentLCDAction.getMessage().getMaxLength() > columns) {
            throw new IllegalArgumentException("Message exceeds " + columns + " LCD columns");
        }
        currentState.getActions().add(currentLCDAction);
        currentLCDAction = null;
    }

    @Override
    public void enterState(ArduinomlParser.StateContext ctx) {
        State local = new State();
        local.setName(ctx.name.getText());
        this.currentState = local;
        if (states.putIfAbsent(local.getName(), local) != null) {
            throw new IllegalArgumentException("Duplicate state " + local.getName());
        }
    }

    @Override
    public void exitState(ArduinomlParser.StateContext ctx) {
        this.theApp.getStates().add(this.currentState);
        this.currentState = null;
    }

    @Override
    public void enterActuatorAction(ArduinomlParser.ActuatorActionContext ctx) {
        String name = ctx.receiver.getText();
        Actuator actuator = actuators.get(name);
        if (actuator == null) {
            throw new IllegalArgumentException("Expected Actuator named " + name);
        }
        SignalAction action = new SignalAction();
        action.setSinglePinBrick(actuator);
        action.setValue(SIGNAL.valueOf(ctx.value.getText()));

        currentState.getActions().add(action);
    }

    @Override
    public void enterLcdAction(ArduinomlParser.LcdActionContext ctx) {
        String name = ctx.receiver.getText();
        DisplayLCD lcd = displays.get(name);
        if (lcd == null) {
            throw new IllegalArgumentException("Expected DisplayLCD named " + name);
        }
        int line = ctx.line == null ? 0 : Integer.parseInt(ctx.line.getText());
        if (line >= lcd.getRows()) {
            throw new IllegalArgumentException("Expected a number between 0 and " + (lcd.getRows() - 1));
        }

        currentLCDAction = new StringAction();
        currentLCDAction.setLcdScreen(lcd);
        currentLCDAction.setLine(line);
        currentLCDAction.setMessage(new CompositeMessage());
    }

    @Override
    public void enterMessagePart(ArduinomlParser.MessagePartContext ctx) {
        CompositeMessage message = (CompositeMessage) currentLCDAction.getMessage();
        if (ctx.text != null) {
            String literal = ctx.text.getText();
            StringBuilder text = new StringBuilder();
            for (int i = 1; i < literal.length() - 1; i++) {
                char character = literal.charAt(i);
                if (character == '\\') {
                    character = literal.charAt(++i);
                    if (character != '\\' && character != '"' && character != '\'') {
                        throw new IllegalArgumentException("Unsupported escape in LCD text");
                    }
                }
                if (Character.isISOControl(character)) {
                    throw new IllegalArgumentException("Unexpected control character in LCD text");
                }
                text.append(character);
            }
            ConstMessage part = new ConstMessage();
            part.setMessage(text.toString());
            message.addPart(part);
            return;
        }

        boolean sensorReference = ctx.sensorRef != null;
        Token reference = sensorReference ? ctx.sensorRef : ctx.actuatorRef;
        String name = reference.getText();
        SinglePinBrick brick = sensorReference ? sensors.get(name) : actuators.get(name);
        if (brick == null) {
            throw new IllegalArgumentException("Expected " +
                    (sensorReference ? "Sensor" : "Actuator") + " named " + name);
        }
        SinglePinBrickMessage part = new SinglePinBrickMessage();
        part.setSinglePinBrick(brick);
        message.addPart(part);
    }

    @Override
    public void enterSignalCondition(ArduinomlParser.SignalConditionContext ctx) {
        String name = ctx.sensorName.getText();
        if (!sensors.containsKey(name)) {
            throw new IllegalArgumentException("Expected Sensor named " + name);
        }
    }

    @Override
    public void enterTransition(ArduinomlParser.TransitionContext ctx) {
        // Creating a placeholder as the next state might not have been compiled yet.
        Binding toBeResolvedLater = new Binding();
        toBeResolvedLater.to = ctx.next.getText();
        toBeResolvedLater.condition = buildCondition(ctx.condition());
        bindings.put(currentState.getName(), toBeResolvedLater);
    }

    private Condition buildSignalCondition(ArduinomlParser.SignalConditionContext ctx) {
        SignalCondition condition = new SignalCondition();
        condition.setSensor(sensors.get(ctx.sensorName.getText()));
        condition.setValue(SIGNAL.valueOf(ctx.value.getText()));
        return condition;
    }

    private Condition buildCondition(ArduinomlParser.ConditionContext ctx) {
        return buildOrCondition(ctx.orCondition());
    }

    private Condition buildOrCondition(ArduinomlParser.OrConditionContext ctx) {
        List<ArduinomlParser.AndConditionContext> parts = ctx.andCondition();
        Condition result = buildAndCondition(parts.get(0));

        for (int i = 1; i < parts.size(); i++) {
            OrCondition combined = new OrCondition();
            combined.setLeftOperand(result);
            combined.setRightOperand(buildAndCondition(parts.get(i)));
            result = combined;
        }

        return result;
    }

    private Condition buildAndCondition(ArduinomlParser.AndConditionContext ctx) {
        List<ArduinomlParser.NotConditionContext> parts = ctx.notCondition();
        Condition result = buildNotCondition(parts.get(0));

        for (int i = 1; i < parts.size(); i++) {
            AndCondition combined = new AndCondition();
            combined.setLeftOperand(result);
            combined.setRightOperand(buildNotCondition(parts.get(i)));
            result = combined;
        }

        return result;
    }

    private Condition buildNotCondition(ArduinomlParser.NotConditionContext ctx) {
        if (ctx.notCondition() != null) {
            NotCondition not = new NotCondition();
            not.setOperand(buildNotCondition(ctx.notCondition()));
            return not;
        }

        if (ctx.condition() != null) {
            return buildCondition(ctx.condition());
        }

        return buildSignalCondition(ctx.signalCondition());
    }

}

