grammar Arduinoml;

/******************
 ** Parser rules **
 ******************/

root            : declaration '{' bricks states '}' EOF;

declaration     : 'app' name=IDENTIFIER 'initial' 'state' initial=IDENTIFIER;

bricks          : 'bricks' (sensor | actuator | lcd)+;
    sensor      : 'Sensor' location;
    actuator    : 'Actuator' location;
    lcd         : 'LCD' name=IDENTIFIER (':' lcdPins)?
                  ('size' columns=NUMBER ',' rows=NUMBER)?;
    lcdPins     : rs=NUMBER ',' (rw=NUMBER ',')? enable=NUMBER ','
                  d4=NUMBER ',' d5=NUMBER ',' d6=NUMBER ',' d7=NUMBER;
    location    : id=IDENTIFIER ':' port=NUMBER;

states          : 'states' state+;
    state       : name=IDENTIFIER '{' action+ transition '}';

action          : actuatorAction | lcdAction;
    actuatorAction : receiver=IDENTIFIER '<=' value=SIGNAL;
    lcdAction      : receiver=IDENTIFIER ('line' line=NUMBER)? ':' lcdMessage;

lcdMessage      : messagePart ('+' messagePart)*;
messagePart     : text=STRING | 'sensor' sensorRef=IDENTIFIER | 'actuator' actuatorRef=IDENTIFIER;

transition : condition '=>' next=IDENTIFIER;

condition       : orCondition;
orCondition     : andCondition (('or' | '||') andCondition)*;
andCondition    : notCondition (('and' | '&&') notCondition)*;
notCondition    : ('not' | '!') notCondition | '(' condition ')' | signalCondition;
signalCondition : sensorName=IDENTIFIER ('is' | '==') value=SIGNAL;


/*****************
 ** Lexer rules **
 *****************/

NUMBER     : [0-9]+;
SIGNAL          : 'HIGH' | 'LOW';
IDENTIFIER      : [a-zA-Z_] [a-zA-Z_0-9]*;
STRING          : '"' ('\\' ~[\r\n] | ~["\\\r\n])* '"'
                | '\'' ('\\' ~[\r\n] | ~['\\\r\n])* '\'';

NEWLINE             : ('\r'? '\n' | '\r')+      -> skip;
WS                  : ((' ' | '\t')+)           -> skip;     // who cares about whitespaces?
COMMENT             : '#' ~( '\r' | '\n' )*     -> skip;     // Single line comments, starting with a #
