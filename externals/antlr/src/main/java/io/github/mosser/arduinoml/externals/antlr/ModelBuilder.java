package io.github.mosser.arduinoml.externals.antlr;

import io.github.mosser.arduinoml.externals.antlr.grammar.ArduinomlBaseListener;
import io.github.mosser.arduinoml.externals.antlr.grammar.ArduinomlParser;
import io.github.mosser.arduinoml.kernel.App;
import io.github.mosser.arduinoml.kernel.behavioral.CompositeMessage;
import io.github.mosser.arduinoml.kernel.behavioral.ConstMessage;
import io.github.mosser.arduinoml.kernel.behavioral.Message;
import io.github.mosser.arduinoml.kernel.behavioral.SignalAction;
import io.github.mosser.arduinoml.kernel.behavioral.SinglePinBrickMessage;
import io.github.mosser.arduinoml.kernel.behavioral.State;
import io.github.mosser.arduinoml.kernel.behavioral.StringAction;
import io.github.mosser.arduinoml.kernel.behavioral.condition.Binary.AndCondition;
import io.github.mosser.arduinoml.kernel.behavioral.condition.Binary.OrCondition;
import io.github.mosser.arduinoml.kernel.behavioral.condition.Condition;
import io.github.mosser.arduinoml.kernel.behavioral.condition.NotCondition;
import io.github.mosser.arduinoml.kernel.behavioral.condition.SignalCondition;
import io.github.mosser.arduinoml.kernel.behavioral.transition.SignalTransition;
import io.github.mosser.arduinoml.kernel.structural.Actuator;
import io.github.mosser.arduinoml.kernel.structural.Brick;
import io.github.mosser.arduinoml.kernel.structural.DisplayLCD;
import io.github.mosser.arduinoml.kernel.structural.LCDPins;
import io.github.mosser.arduinoml.kernel.structural.SIGNAL;
import io.github.mosser.arduinoml.kernel.structural.Sensor;
import io.github.mosser.arduinoml.kernel.structural.SinglePinBrick;
import org.antlr.v4.runtime.Token;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ModelBuilder extends ArduinomlBaseListener {
    private final Map<String, Brick> bricks = new LinkedHashMap<>();
    private final Map<String, State> states = new LinkedHashMap<>();
    private final Map<State, Token> destinations = new LinkedHashMap<>();
    private final Map<Integer, String> pinOwners = new LinkedHashMap<>();

    private App app;
    private State currentState;
    private Token initialState;
    private boolean built;

    public App retrieve() {
        if (!built) {
            throw new IllegalStateException("Cannot retrieve a model that was not created!");
        }
        return app;
    }

    @Override
    public void enterRoot(ArduinomlParser.RootContext ctx) {
        app = new App();
        built = false;
        bricks.clear();
        states.clear();
        destinations.clear();
        pinOwners.clear();
    }

    @Override
    public void exitRoot(ArduinomlParser.RootContext ctx) {
        app.setInitial(resolve(states, initialState, State.class));
        destinations.forEach((state, destination) ->
                state.getTransition().setNext(resolve(states, destination, State.class)));
        built = true;
    }

    @Override
    public void enterDeclaration(ArduinomlParser.DeclarationContext ctx) {
        app.setName(ctx.name.getText());
        initialState = ctx.initial;
    }

    @Override
    public void enterSensor(ArduinomlParser.SensorContext ctx) {
        addSinglePinBrick(new Sensor(), ctx.location());
    }

    @Override
    public void enterActuator(ArduinomlParser.ActuatorContext ctx) {
        addSinglePinBrick(new Actuator(), ctx.location());
    }

    private void addSinglePinBrick(SinglePinBrick brick, ArduinomlParser.LocationContext location) {
        int pin = number(location.port, 0, Integer.MAX_VALUE);
        addBrick(brick, location.id, pin);
        brick.setPin(pin);
    }

    @Override
    public void enterLcd(ArduinomlParser.LcdContext ctx) {
        DisplayLCD lcd = new DisplayLCD();
        LCDPins pins = lcd.getLcdPins();
        ArduinomlParser.LcdPinsContext wiring = ctx.lcdPins();
        if (wiring != null) {
            pins.setRs(number(wiring.rs, 0, Integer.MAX_VALUE));
            // The six-pin syntax leaves RW at the model default.
            if (wiring.rw != null) {
                pins.setRw(number(wiring.rw, 0, Integer.MAX_VALUE));
            }
            pins.setEnable(number(wiring.enable, 0, Integer.MAX_VALUE));
            pins.setD4(number(wiring.d4, 0, Integer.MAX_VALUE));
            pins.setD5(number(wiring.d5, 0, Integer.MAX_VALUE));
            pins.setD6(number(wiring.d6, 0, Integer.MAX_VALUE));
            pins.setD7(number(wiring.d7, 0, Integer.MAX_VALUE));
        }
        if (ctx.columns != null) {
            lcd.setColumns(number(ctx.columns, 1, 255));
            lcd.setRows(number(ctx.rows, 1, 255));
        }
        addBrick(lcd, ctx.name, pins.getRs(), pins.getRw(), pins.getEnable(),
                pins.getD4(), pins.getD5(), pins.getD6(), pins.getD7());
    }

    private void addBrick(Brick brick, Token name, int... pins) {
        brick.setName(name.getText());
        if (bricks.putIfAbsent(brick.getName(), brick) != null) {
            throw error(name, "Duplicate brick " + brick.getName());
        }
        for (int pin : pins) {
            String owner = pinOwners.putIfAbsent(pin, brick.getName());
            if (owner != null) {
                throw error(name, "Pin " + pin + " is already used by " + owner);
            }
        }
        app.getBricks().add(brick);
    }

    @Override
    public void enterState(ArduinomlParser.StateContext ctx) {
        currentState = new State();
        currentState.setName(ctx.name.getText());
        if (states.putIfAbsent(currentState.getName(), currentState) != null) {
            throw error(ctx.name, "Duplicate state " + currentState.getName());
        }
        app.getStates().add(currentState);
    }

    @Override
    public void enterActuatorAction(ArduinomlParser.ActuatorActionContext ctx) {
        SignalAction action = new SignalAction();
        action.setSinglePinBrick(resolve(bricks, ctx.receiver, Actuator.class));
        action.setValue(SIGNAL.valueOf(ctx.value.getText()));
        currentState.getActions().add(action);
    }

    @Override
    public void enterLcdAction(ArduinomlParser.LcdActionContext ctx) {
        DisplayLCD lcd = resolve(bricks, ctx.receiver, DisplayLCD.class);
        int line = ctx.line == null ? 0 : number(ctx.line, 0, lcd.getRows() - 1);
        Message message = buildMessage(ctx.lcdMessage());
        if (message.getMaxLength() > lcd.getColumns()) {
            throw error(ctx.lcdMessage().start, "Message exceeds " + lcd.getColumns() + " LCD columns");
        }

        StringAction action = new StringAction();
        action.setLcdScreen(lcd);
        action.setLine(line);
        action.setMessage(message);
        currentState.getActions().add(action);
    }

    private Message buildMessage(ArduinomlParser.LcdMessageContext ctx) {
        List<Message> parts = new ArrayList<>();
        for (ArduinomlParser.MessagePartContext part : ctx.messagePart()) {
            parts.add(buildMessagePart(part));
        }
        if (parts.size() == 1) {
            return parts.get(0);
        }
        CompositeMessage message = new CompositeMessage();
        message.setParts(parts);
        return message;
    }

    private Message buildMessagePart(ArduinomlParser.MessagePartContext ctx) {
        if (ctx.text != null) {
            ConstMessage message = new ConstMessage();
            message.setMessage(decodeString(ctx.text));
            return message;
        }
        SinglePinBrickMessage message = new SinglePinBrickMessage();
        SinglePinBrick source = ctx.sensorRef != null
                ? resolve(bricks, ctx.sensorRef, Sensor.class)
                : resolve(bricks, ctx.actuatorRef, Actuator.class);
        message.setSinglePinBrick(source);
        return message;
    }

    @Override
    public void enterTransition(ArduinomlParser.TransitionContext ctx) {
        SignalTransition transition = new SignalTransition();
        transition.setCondition(buildCondition(ctx.condition()));
        currentState.setTransition(transition);
        destinations.put(currentState, ctx.next);
    }

    private static <T> T resolve(Map<String, ?> symbols, Token token, Class<T> type) {
        Object value = symbols.get(token.getText());
        if (!type.isInstance(value)) {
            throw error(token, "Expected " + type.getSimpleName() + " named " + token.getText());
        }
        return type.cast(value);
    }

    private static int number(Token token, int min, int max) {
        try {
            int value = Integer.parseInt(token.getText());
            if (value >= min && value <= max) {
                return value;
            }
        } catch (NumberFormatException ignored) {
            // Report the range with the location in the source.
        }
        throw error(token, "Expected a number between " + min + " and " + max);
    }

    private static String decodeString(Token token) {
        String literal = token.getText();
        StringBuilder text = new StringBuilder();
        for (int i = 1; i < literal.length() - 1; i++) {
            char character = literal.charAt(i);
            if (character == '\\') {
                character = literal.charAt(++i);
                if (character != '\\' && character != '"' && character != '\'') {
                    throw error(token, "Unsupported escape in LCD text");
                }
            }
            if (Character.isISOControl(character)) {
                throw error(token, "Unexpected control character in LCD text");
            }
            text.append(character);
        }
        return text.toString();
    }

    private static IllegalArgumentException error(Token token, String message) {
        return new IllegalArgumentException("line " + token.getLine() + ":" +
                token.getCharPositionInLine() + " " + message);
    }

    private Condition buildSignalCondition(ArduinomlParser.SignalConditionContext ctx) {
        SignalCondition condition = new SignalCondition();
        condition.setSensor(resolve(bricks, ctx.sensorName, Sensor.class));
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

