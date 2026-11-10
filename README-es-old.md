# INSTRUMENT
### v0.1.prealpha.0
#### afterthought

# IMPORTANT / IMPORTANTE

#### English:
INSTRUMENT is about to be publicly released on April 24th, 2019.

Expect turbulence in this repository while this date approaches.

#### Español:
INSTRUMENT está a punto de ser liberado públicamente el 24 de abril, 2019.

Espere turbulencia en este repositorio mientras se acerca esa fecha.

Ese día se publicará este documento en español.




# Quick Tutorial


INSTRUMENT es una librería para hacer música con código en vivo, dentro del entorno de SuperCollider.

Ofrece una interfaz de programación (API) para la creación de composiciones desde cero, "al vuelo". INSTRUMENT se enfoca en el lenguaje musical: ritmo, armonía, melodía, procesamiento de audio.

Una de sus motivaciones principales es facilitar la integración con la increíble JITLib, que permite incorporar síntesis mutante en los actos en vivo.

INSTRUMENT también facilita la conexión con dispositivos MIDI, con una interfaz sencilla que facilita su mapeo a diferentes parámetros sonoros.

Su nombe está inspirado por el famoso documental sobre Fugazi, la banda favorita de furenku.

INSTRUMENT es una iniciativa independiente y voluntara operando desde el subterráneo del código en vivo mexicano.

Para preguntas, consultas, conversaciones divertidas, por favor contactarme a furenku@gmail.com.


## Disclaimers:

- Documentation is still a work in progress... more news soon.
- INSTRUMENT is not officially released yet: the API is subject to change in the near future
before the v.1 release.


# Installation:

- Clone the repo or download the .zip file and place it inside your SuperCollider 'Extensions/' folder. Recompile.
- Load SynthDefs by running 'Sounds/load-synths.scd';
- You can check currently existing Synthdefs [here](https://github.com/punksnotdev/INSTRUMENT/tree/master/SuperCollider/Sounds/SynthDefs)




Evaluate following code lines or groups one by one:


```SuperCollider

~~// First, boot~~
// Primero, arrancar el servidor
(
~~// useful snippet for increasing default memory~~
// fragmento de código útil para incrementar memoria
s.options.memSize=2048*1024;
s.options.maxNodes=128*1024;
s.boot;

)

```

## Synths


Cargar los Synthdefs incluidos


Primero, carguemos los sintetizadores incluidos.


```SuperCollider
i.synths = i.loadSynths(Platform.userExtensionDir++"/INSTRUMENT/Sounds/SynthDefs/*");
```


Ver **Cargado Automático de Sintetizadores**, al final de este documento para más información.




## Secuenciado básico:


```SuperCollider

s.volume=(-12)
(
i=INSTRUMENT().play;
i.kick=INSTRUMENT(\kickElectro);
i.kick.seq("1");


// disparar sintes con distintos valores de amplitud
i.kick.seq("1 0.1 0.75");

// this also works
i.kick.seq([1, 0.1, 0.75]);

i.kick.stop;


// Press Ctrl/Cmd + . to stop the server

```

**.seq** method allows to sequence any parameter. In previous example, the default parameter 'trigger' is being automatically passed.

Lets pass a different parameter, *note*.

```SuperCollider

i=INSTRUMENT().play;

i.bass=INSTRUMENT(\tranceBazz);

i.bass.seq(\note, "0 2 3 5");


```

There are shorthands 'seq' methods for some common parameters, some of them:

- trigger
- note
- chord
- vol
- pan
- fx
- fxSet

```SuperCollider

(
i=INSTRUMENT().play;

i.bass=INSTRUMENT(\tranceBazz);
// play notes
i.bass.note("0 2 3 5");
// make it a bass, please:

i.bass.octave=3;

)



## Set tempo

```SuperCollider


i.tempo=180;
i.tempo=140;
i.tempo=120;

```

## Add silences

```SuperCollider

i.kick.seq("1   0.5");
// array notation equivalent:
i.kick.seq([1, \r, \r, \r, 0.5]);


```

## Change instrument parameters:

```SuperCollider


i.kick.amp=1/2;
i.kick.amp=3/4;
i.kick.amp=1;

i.kick.clock=2;
i.bass.clock=4;

```

## Repeating events:

```SuperCollider

i.kick.seq("1   0.5xxxx");
i.bass.note("0 2xx 3xxx");


```
## Changing steps duration

```SuperCollider

// al subsequent events are afected
i.kick.seq("1 :0.25 1xxx ");
i.kick.seq("1 :0.25 1xxx :0.125 1xxx ");


```

## Sequencing patterns

```SuperCollider

// Ctrl/Cmd + Period

i=INSTRUMENT().play;
i.kick=INSTRUMENT(\kickElectro);


i.kick.clock=2;
i.kick[0].seq("1");
i.kick[1].seq("1xx  1");
i.kick[2].seq("1  1xx  1 ").speed(2);

```

## Removing patterns:

```SuperCollider


i.kick.rm(\seq,0);
i.kick.rm(\trigger,1);
i.kick.rm(\trigger,2);


```

## Control pattern speeds

```SuperCollider


i.kick[0].seq("1").speed(1);
i.kick[1].seq("1").speed(2);
i.kick[2].seq("1").speed(4);


```

## Controlling pattern repetitions

```SuperCollider

i.kick[0].seq("1").speed(1).repeat(4);
// different names for the same function:
i.kick[1].seq("1").speed(2).do(8);
i.kick[2].seq("1").speed(4).x(16);


```

## Jump to position

```SuperCollider



(
	i = INSTRUMENT().play;
	i.hihat=INSTRUMENT(\hihatElectro);
	i.hihat.seq("1xx :0.25 1xxx :0.5 1xxx :2 1").speed(2);
)

i.hihat.go(0);
i.hihat.go(4);


```

## Create a basic beat

```SuperCollider

(
i = INSTRUMENT().play;
i.kick=INSTRUMENT(\kickElectro);
i.hihat=INSTRUMENT(\hihatElectro);
i.clap=INSTRUMENT(\clapElectro);

i.kick.seq("1").speed(2);
i.hihat.seq(" 1").speed(4);
i.clap.seq(" 1").speed(2);
)


```

## Setting parameters

```SuperCollider


(

i = INSTRUMENT().play;

i.bass=INSTRUMENT(\tranceBazz);
i.bass.note("0 2 3");
)

i.bass.set(\rel,2);
i.bass.set(\rel,0.2);
i.bass.set(\gain,0.1);
i.bass.set(\gain,2);

```


## Sequencing parameters

```SuperCollider




i.bass.seq(\rel,[2,0.2,1]);

// rests in params:
i.bass.seq(\rel,[2,0.2,\r,\r,1]);



```

## Sequencing synthdefs:

```SuperCollider

(
i=INSTRUMENT().play;
i.kick=INSTRUMENT(\kickDeep);
i.kick.seq("1");
i.kick.synthdef([\kickSyn1,\kickSyn2,\kickSyn3]);
)


```

## FX (Effects)

```SuperCollider


(
	i=INSTRUMENT().play;

	i.clap=INSTRUMENT(\clapElectro);
	// play notes
	i.clap.note("0 2 3 5");
	// make it a clap, please:

	i.clap.octave=3;

)

i.clap.fx=\reverb;

i.clap.fxSet(\wet,0);
i.clap.fxSet(\wet,1);
i.clap.fxSet(\wet,3/4);

i.clap.fxSet(\room,7/8);
i.clap.fxSet(\damp,7/8);

i.clap.fxSet(\room,1/8);
i.clap.fxSet(\damp,1/8);


i.clap.fxSet(\room,1);
i.clap.fxSet(\damp,1);


i.clap.stop;

i.clap.fx=nil;
i.clap.play;

i.clap.fx=\reverb;


```


```

## Sequencing fx parameters

```SuperCollider

(
	i = INSTRUMENT().play;

	i.clap=INSTRUMENT(\clapElectro);
	i.clap.seq(" 1  :0.25 1xx").speed(2);

	i.clap.fx = \reverbLPF;
	i.clap.fxSet([
		(filterHz:3000),
		(filterHz:1000),
		(filterHz:2000),
		// more than one parameter:
		(filterHz:3000,q:0.1),
		(filterHz:300,q:0.01),
	]).speed(1/2);
)


```

## Sequencing fx

```SuperCollider

(
	i = INSTRUMENT().play;

	i.clap=INSTRUMENT(\clapElectro);
	i.clap.seq(" 1  :0.25 1xx").speed(2);

	i.clap.fx([\reverb,\reverbLPF,\delay2]).speed(1/4);
)



```

## Grouping INSTRUMENTS

```SuperCollider


(
i = INSTRUMENT().play;

i.kick=INSTRUMENT(\kickElectro);
i.hihat=INSTRUMENT(\hihatElectro);
i.clap=INSTRUMENT(\clapElectro);

i.kick.seq("1xx :0.25 1xxx ").speed(2);
i.hihat.seq(" 1").speed(4);
i.clap.seq(" 1  :0.25 1xx").speed(2);


i.drums=[\kick,\hihat,\clap];

i.drums.clock=1/2;
i.drums.clock=2;
i.drums.clock=1;
i.drums.amp=1/2;
i.drums.amp=1;
)

// add fx to group
i.drums.fx = \delay2;
i.drums.fx = nil;


```

## Array manipulation

```SuperCollider


(

i = INSTRUMENT().play;

i.bass=INSTRUMENT(\tranceBazz);
i.hihat=INSTRUMENT(\hihatElectro);
)

i.bass.note("0 2 3").pyramid.mirror;

// randomness
i.bass.note("0 2 3 5 7 10 12").random;
i.bass.note("0 2 3 5 7 10 12").random;


i.hihat.seq("1xxxxxxxxx").speed(8).maybe(0.5); // default value
i.hihat.seq("1xxxxxxxxx").speed(8).maybe(0.25);
i.hihat.seq("1xxxxxxxxx").speed(8).maybe(0.75);


```


A small composition:

```SuperCollider
// Ctrl/Cmd + .


(

i = INSTRUMENT().play;

i.voices = (

	a: INSTRUMENT(\distPad1),
	b: INSTRUMENT(\distPad2),
	c: INSTRUMENT(\distNote1),
	d: INSTRUMENT(\distNote2),

);


i.voices.a.note("0 2  0 2 3   0 2 3 7    0 2 3 7 14").speed(1/4);
i.voices.a.amp=1.5;
i.voices.a.set(\rel,8);

i.voices.b.note("0 2  0 2 3   0 2 3 7    0 2 3 7 14").speed(1/2).random;
i.voices.b.octave=6;
i.voices.b.amp=1/4;

i.voices.c.note("0 2  0 2 3   0 2 3 7    0 2 3 7 14").speed(2).random;
i.voices.c.octave=8;
i.voices.c.amp=1/4;

i.voices.d.note("0 2  0 2 3   0 2 3 7    0 2 3 7 14").speed(3).random;
i.voices.d.octave=7;
i.voices.d.amp=1/3;

)


```


## Sequencing events:

```SuperCollider

i.every(4,{

	i.hihat.seq("1xxxxxxxxx").speed(8).maybe(0.75);

});


```

## Controlling NodeProxies

```SuperCollider

i = INSTRUMENT().play;

p=ProxySpace.push(s);
~sound.play;
~sound = {|notes=#[60,65,67,72],gain=1| (SinOsc.ar(notes.midicps)*gain).tanh / 4 ! 2 };


i.notes=INSTRUMENT(~sound);
i.notes.seq(\gain,[3,1,13]).speed(1/2);


```

## Chord progressions:

```SuperCollider


// Class 'C' is an alias for 'I8TChord':
// C( interval, chordtype/chordarray, inversion, additional );

(

i.notes.chord([
	C(0,\m),
	C(7,\M,1),
	C(3,\Mmaj7),
	C(1,\m,0,[16])
]).speed(1/2);

)

// remove fx sequence
i.notes.rm(\gain);

(

i.notes.chord([
	C(0,\m),
	C(0,\m,1),
	C(0,\m,2),
	C(0,\m,2,[14]),
	C(7,[6,10,16])
]).speed(1/4);

)

// different chord types:
(
	i.notes.chord([

		C(0,\M),
		C(0,\m),
		C(0,\M7),
		C(0,\m7),
		C(0,\dim),
		C(0,\aug),
		C(0,\Mmaj7),
		C(0,\mmaj7),
		C(0,\M9),
		C(0,\M9m),
		C(0,\m9),
		C(0,\m9m),
		C(0,\sus2),
		C(0,\sus4),

		// custom chord type
		C(0,[6,10,15]),

	]).speed(1/2);
)


```

## Sequencing different progressions:

```SuperCollider


(

	i.notes[0].chord([
		C(0,\m),
		C(1,\M,0,[16]),
	]).speed(1/2).do(2);

	i.notes[1].chord([
		C(0,\m),
		C(3,\sus2),
		C(2,\dim),
		C(7,\M)
	]).speed(1/2).do(3);


)





```


## Escalas y tonalidades

INSTRUMENT tiene una tonalidad y una escala globales, que los instrumentos y grupos pueden sobrescribir. Nada cambia hasta que defines una: la tonalidad por defecto es Do (C), así que los patches existentes suenan exactamente igual.

```supercollider
i.key = 'Dm';          // Re menor (eólico): tónica y modo
i.key = 'D';           // una tónica sola es mayor
i.scale = \dorian;     // cambia sólo el modo y conserva la tónica -> Re dórico
i.key = 'D dorian';    // tónica + modo; también 'D_dorian' o \d_dorian
i.scale = Scale.hijazKar;          // cualquier Scale de SC o nombre de Scale
i.scale = [0, 2, 3, 7, 8];          // escala propia (semitonos sobre la tónica)
i.key = nil;           // vuelve a Do mayor (sin definir)
```

Se aceptan: `'C'`, `'Dm'`, `'F#m'`, `'Bb'`, `'Ebmaj'`, `'A minor'`, `'D dorian'`, `'D_dorian'`, `\d_dorian` y cualquier nombre de `Scale.names`. Los nombres van en inglés y en notación de letras. `scale` y `key` están reservados: no se puede llamar `i.scale` ni `i.key` a un instrumento.

### Tonalidad y números de nota

La tónica mueve las notas numéricas. Los nombres de nota quedan absolutos:

```supercollider
i.key = 'D';
i.bass.note("0 4 7");       // Re Fa# La  (números + 2)
i.bass.note("C Eb G");      // Do Mib Sol (los nombres no se mueven)
```

### Grados de la escala: `.degree`

`.degree` toca grados de la escala actual. Se cuentan desde 0: 0 es la tónica.

```supercollider
i.key = 'Dm';
i.bass.degree("0 2 4 7");       // Re Fa La Re5
i.bass.degree("-1 0 7 14");     // bajo la tónica, tónica, una octava arriba, dos octavas arriba
i.bass.degree("2b 3# 6bb");     // alteraciones como sufijo: b baja, # sube
i.bass.degree("0,2,4  3,5,7");  // acordes de grados (coma, sin espacios)
i.bass.degree([0, 2, 4]);       // también con arreglos
i.bass.degree("0 2.5 4");       // decimales: entre dos grados vecinos (microtonal)
i.bass.degree("0 2 4").transport(1);  // transporte diatónico; conserva las alteraciones
```

Al pasar el final de la escala se sube una octava (7 en una escala de 7 notas, 5 en una pentatónica). Los grados negativos bajan.

### Por instrumento y por grupo

```supercollider
i.key = 'Dm';
i.bass.scale = \phrygian;  // modo propio sobre la tónica global: Re frigio. Sigue los cambios de i.key
i.lead.key = 'F';          // tónica y modo propios: Fa mayor. Ignora i.key
i.lead.key = nil;          // vuelve a heredar la tonalidad global
i.voices.key = 'G';        // un grupo pasa su tonalidad a todos sus miembros (como .octave)
```

### `i.scale.dorian([0,1,3])`

Un nombre de modo sobre una escala convierte grados en semitonos fijos sobre la tónica actual. Se usan con `.note`, que suma la tonalidad:

```supercollider
i.scale.dorian([0, 1, 3]);        // -> [0, 2, 5]
i.bass.note(i.scale.dorian([0, 1, 3, 4]));
i.scale.dorian;                   // sin argumento: la escala con ese modo
```

### Acordes de la escala

```supercollider
i.key = 'C';
i.pad.chord("ii7 V7 I:2");          // números romanos en .chord, .note o .degree
i.pad.chord("V7/V V7 I");           // dominante secundaria
i.pad.chord("I^1 IV^2 V7^3 I");     // ^n = inversión
i.pad.note([C(\ii), C(\V7, 1), C(\I)]);
i.pad.note([i.scale.chord(1), i.scale.chord(4, 4)]);  // acordes diatónicos por grado
// chord(grado, tamaño = 3 (tríada), 4 (séptima), 5 (novena); inversión; add: grados extra sobre la fundamental)
```

Los números romanos y `i.scale.chord(...)` se resuelven **al sonar**, así que siguen los cambios de tonalidad. `C(0,\m)` y los demás acordes normales son números de nota: se mueven con la tonalidad como cualquier número de `.note`.

Números romanos:
- `I`...`VII` en MAYÚSCULA = tercera mayor; en minúscula = tercera menor. La fundamental es el grado de la escala (en La menor, `III` = Do y `VII` = Sol).
- `b` o `#` antes del número bajan o suben la fundamental (`bVII`, `#ivo`).
- Sufijos:
  - `7`: séptima menor (`V7` = dominante, `ii7` = menor 7).
  - `maj7`, `M7`: séptima mayor.
  - `m`, `m7`, `M`: fuerzan tríada menor, menor 7 o tríada mayor.
  - `o`, `dim`, `o7`, `dim7`: disminuido, disminuido 7.
  - `ø`, `ø7`, `m7b5`: semidisminuido.
  - `+`, `aug`, `+7`: aumentado.
  - `9`, `maj9`: novenas.
  - `sus2`, `sus4`, `sus`, `7sus4`: suspendidos.
- `^n` = inversión.
- `X/Y` = acorde aplicado: X de la tonalidad mayor de Y (`V7/V`). `IV/V` es IV de V (= I), no Fa sobre Sol.
- Posición cerrada desde la fundamental, sin duplicar notas. Pensado para escalas de 7 notas.

### Cambiar la tonalidad en vivo

Los cambios se aplican de inmediato, desde la siguiente nota. La tonalidad también se puede secuenciar:

```supercollider
i.bass.seq(\key, "Dm:2 G C F");            // por instrumento (como \octave)
i.seq(\key, "Dm:2 Gm:2 C F").speed(1/4);   // progresión global: la siguen los instrumentos sin tonalidad propia
i.conductor.rm(\key);                      // quitarla (también i.conductor.stop / .play)
```

Dentro de los patrones de texto, `p`, `f` y `x` son operadores. Para modos que los contienen (`phrygian`, `mixolydian`) o tónicas con `f` minúscula, usa un arreglo: `['F#m', 'E phrygian']`.


## Armonía y contrapunto

INSTRUMENT puede escribir contrapunto contra una melodía, conducir las voces de una progresión de acordes, armonizar melodías e inventar un cantus firmus. Sigue las reglas clásicas del contrapunto de primera especie (nota contra nota):
- solo consonancias contra el bajo;
- sin quintas ni octavas paralelas u ocultas;
- sin saltos torpes;
- las voces se quedan en su registro y no se cruzan;
- una cadencia correcta (con musica ficta en los modos).

Usa los mismos valores que `.note`: semitonos relativos a Do en la octava del instrumento, y también acepta nombres de notas. Las voces nuevas siguen el ritmo de la melodía nota por nota, y los silencios pasan a todas las voces.

Cada llamada calcula una frase completa que se repite en loop. Para obtener otra, vuelve a ejecutarla (o usa `.next`). Como con cualquier patrón, el cambio entra en la siguiente barra de compás.

```SuperCollider

i = INSTRUMENT();

i.cantus = i.synths.note.dist[1];
i.alto = i.synths.note.dist[2];

i.cantus.note("D F E D G F A G F E D");

// contrapunto contra lo que está tocando i.cantus
i.alto.counterpoint(i.cantus);

// ...o contra una melodía: nombres de notas, semitonos o grados de la escala
i.alto.counterpoint("D F E D G F A G F E D");
i.alto.counterpoint([0, 2, 1, 0, 3, 2, 4, 3, 2, 1, 0], scale: "D dorian", degrees: true);

// contrapunto debajo de la melodía; varias voces en un instrumento suenan como acordes
i.alto.counterpoint(i.cantus, cantus: \above);
i.alto.counterpoint(i.cantus, voices: 4);


// grupos: una voz por instrumento. Los miembros se toman en orden alfabético de nombre:
// el primero toca la melodía y los demás las otras voces, de grave a agudo
i.voces = (
	v1: i.synths.note.dist[1],
	v2: i.synths.note.dist[2],
	v3: i.synths.note.dist[3]
);

i.voces.counterpoint("D F E D G F A G F E D");
i.voces.counterpoint("D F E D G F A G F E D", cantus: \middle);

// sin melodía: inventa un cantus firmus al estilo de Fux y un contrapunto
i.voces.counterpoint(length: 10);
i.voces.counterpoint(length: 8, scale: \phrygian);


// conducción de voces de una progresión (v1 = bajo ... la última = voz superior)
i.voces.voicelead([C(0,\m), C(5,\m), C(7,\M7), C(0,\m)]);

// en un solo instrumento: acordes con buena conducción de voces
i.notes.voicelead([C(0,\M), C(9,\m), C(5,\M), C(7,\M)]).speed(1/2);

// C() con inversión explícita conserva ese bajo; sin inversión se elige libremente
i.notes.voicelead([C(0,\M), C(5,\M,2), C(7,\M,1), C(0,\M,0)]);


// armonizar una melodía (el primer miembro toca la melodía arriba)
i.voces.harmonize("E D C D E E E D D E G G");
i.voces.harmonize("A B C B A G# A", key: "Am");

```

### Escala y tonalidad

- `scale:` acepta un `Scale` de SC (`Scale.dorian`), un símbolo (`\dorian`) o un texto (`"D dorian"`, `"Dm"`).
- `key:` acepta `"D"`, `"Dm"` o un número (clase de altura).
- Sin ellos se usa la escala del instrumento o del grupo, o si no la global (`i.key` / `i.scale`, ver *Escalas y tonalidades*).
- Si no hay ninguna tonalidad definida, el modo se deduce de la melodía: su última nota se toma como final, y gana la lectura con menos alteraciones.
- En los modos sin sensible (dórico, mixolidio, eólico), la nota anterior a la final se eleva en la cadencia (musica ficta). Se desactiva con `ficta: false`.

### Reglas

`I8THarmony.rules` lista las reglas y sus valores. Cada regla se puede cambiar en cada llamada:

```SuperCollider

i.alto.counterpoint(i.cantus, rules: (parallelFifths: false));     // permitir quintas paralelas
i.alto.counterpoint(i.cantus, rules: (hiddenPerfects: \soft));     // una regla estricta pasa a ser penalización
i.alto.counterpoint(i.cantus, rules: (stepwise: 4, unison: \hard)); // cambiar un peso / volver estricta una regla
i.alto.counterpoint(i.cantus, strictness: 0.5);  // más libre: las reglas secundarias pasan a ser penalizaciones

```

Los valores posibles son:
- `false`: apagada.
- `true`: el valor por defecto.
- `\hard`: estricta.
- `\soft`: penalización.
- Un número: peso, y un peso negativo la favorece.

Si no existe una solución estricta, las reglas se relajan poco a poco: se muestra un aviso y se devuelve el mejor intento. `.report` muestra qué reglas se rompieron.

### Semillas, historial y regeneración en vivo

```SuperCollider

r = i.voces.counterpoint("D F E D G F A G F E D");
// -> counterpoint #3 · D dorian · 3 voices · 11 steps · seed 482113 · ok

r.next;      // misma melodía, nueva semilla
r.report;    // voces y problemas
r.voices;    // arreglos de semitonos, de grave a agudo
r.chords;    // un acorde por paso, por ejemplo para un Proxy con control `notes`

i.voces.counterpoint("D F E D G F A G F E D", seed: 482113);  // repetir un resultado

i.voces.harmony.history;       // los últimos 20 resultados
i.voces.harmony.recall(3);     // volver a mandar el resultado #3
i.voces.harmony.recall(-1);    // el anterior al último
i.voces.harmony.next;          // regenerar la última llamada

i.every(16, { i.voces.harmony.next });  // un contrapunto nuevo cada 16 tiempos

```

### Modo en vivo

En modo `\live` las voces no calculan la frase de antemano. Cada voz elige su nota al momento de tocarla, con probabilidades ponderadas por las reglas y reaccionando a lo que acaba de sonar. Cambia en cada vuelta y no puede ver hacia adelante, así que respeta las reglas la mayor parte del tiempo y las cadencias son aproximadas.

```SuperCollider

i.voces.counterpoint("D F E D G F A G F E D", mode: \live);
i.voces.harmony.last.report;   // qué tan seguido se han respetado las reglas

// sin instrumentos
I8THarmony.counterpoint("D F E D G F A G F E D", 3).voices;
I8THarmony.check([[2, 5, 4, 2], [9, 12, 11, 9]]);   // -> quintas paralelas

```


## Mixer

```SuperCollider


(
	i=INSTRUMENT().play;

	i.kick=INSTRUMENT(\kickElectro);
	i.hihat=INSTRUMENT(\hihatElectro);
	i.snare=INSTRUMENT(\snareElectro);
	// play notes
	i.kick.seq("1");
	i.snare.seq("1").speed(2);
	i.hihat.seq("1").speed(3);
	// make it a hihat, please:

	i.hihat.octave=3;

)


// Mixer EQ

i.mixer.getChannel(\kick).set(\low,0);
i.mixer.getChannel(\kick).set(\low,1);
i.mixer.getChannel(\kick).set(\low,0.5);

i.mixer.getChannel(\hihat).set(\middle,0);
i.mixer.getChannel(\hihat).set(\middle,1);
i.mixer.getChannel(\hihat).set(\middle,0.5);

i.mixer.getChannel(\snare).set(\high,0);
i.mixer.getChannel(\snare).set(\high,1);
i.mixer.getChannel(\snare).set(\high,0.5);


// Mixer FX Chain

i.kick.stop;
i.hihat.stop;

i.mixer.getChannel(\snare).addFx(\lpf);
i.mixer.getChannel(\snare).addFx(\reverb);

i.mixer.getChannel(\snare).fxSet(\reverb,\wet,0);
i.mixer.getChannel(\snare).fxSet(\reverb,\wet,1);
i.mixer.getChannel(\snare).fxSet(\reverb,\wet,1/2);
i.mixer.getChannel(\snare).fxSet(\reverb,\room,0);
i.mixer.getChannel(\snare).fxSet(\reverb,\room,1);
i.mixer.getChannel(\snare).fxSet(\reverb,\damp,1);


// check this out:

i.mixer.getChannel(\snare).fxSet(\reverb,\wet,1);


i.mixer.getChannel(\snare).fxSet(\lpf,\q,0.025);
i.mixer.getChannel(\snare).fxSet(\lpf,\filterHz,1900);
i.mixer.getChannel(\snare).fxSet(\lpf,\filterHz,900);
i.mixer.getChannel(\snare).fxSet(\lpf,\filterHz,500);
i.mixer.getChannel(\snare).fxSet(\lpf,\filterHz,300);


i.mixer.getChannel(\snare).addFx(\gateDistort)
i.mixer.getChannel(\snare).fxSet(\gateDistort,\gain,3**4)

i.mixer.getChannel(\snare).fxSet(\lpf,\filterHz,3000);

i.mixer.getChannel(\snare).removeFx(\gateDistort)

i.snare.stop;


```

## Loopers:

```SuperCollider


i=INSTRUMENT().play;


// create looper connected to audio interface's first audio input:
i.loop1=Looper(0);

//

// record looper for the 1st channel:
i.loop1.rec;
i.loop1.start;

i.loop1.fx=\reverb;
i.loop1.fxSet(\room,3/4);

// replace
i.loop1.rec;
i.loop1.start;

i.loop1.stop(2);

i.loop1.rec(1);
i.loop1.start(1);

i.loop1.rec(2);
i.loop1.start(2);

i.loop1.rec(2);
i.loop1.start(2);


i.loop1.amp=0.5;
i.loop1.amp=1;
i.loop1.amp=0;
i.loop1.amp=0.3;
i.loop1.amp=1;


// sequence amp
i.loop1.amp("1 0.3 1 0.5 0 0.1")


i.loop1.rate = 1/2;

i.loop1.rate = -1;
i.loop1.rate([1, 2, -1, \r, 3, \r , 1/2]).speed(1);

// remove rate sequencer:

i.loop1.rm(\rate,0);


i.loop1.rate(1/8);
i.loop1.rate(2.5);


// record another layer
i.loop1.rec;
i.loop1.start;


// change rate separately for each of the layers:

i.loop1.rate(1,0);
i.loop1.rate(1.5,1);

i.loop1.rate(3,0);
i.loop1.rate(1/4,1);

i.loop1.rate(4,0);
i.loop1.rate(1/2,0);

i.loop1.rate(1/2,1);
i.loop1.rate(1/4,1);



// add fx:

i.loop1.fx=\reverb;

i.loop1.fxSet(\wet,1);

i.loop1.fxSet(\rv1,1);
i.loop1.fxSet(\rv2,1);

i.loop2.fxSet(\gain,33.3);

i.loop1.fx=\revlpf;
i.loop1.fxSet(\filterHz,200)
i.loop1.fxSet(\filterHz,1200)


i.loop1.amp(0.5,0)
i.loop1.amp(0.5,1)



i.loop1.fx=nil

i.loop1.amp(0.5);

i.loop1.rate(1);


// create another separate looper:

i.loop2=Looper(0);
i.loop2.rec;
i.loop2.start;
i.loop2.amp=0.5;
i.loop2.rate([1, 2, -1, \r, 3, \r , 1/2]).speed(2);
i.loop2.rm(\rate,0);
i.loop2.amp("1 0.3 1 0.5 0 0.1").speed(4)
i.loop2.rm(\amp,0);
i.loop2.rm(\amp,0);
i.loop2.rate = 1/3;
i.loop2.rate = -1;
i.loop2.rate(1/2);
i.loop2.rate(-3);
i.loop2.rec;
i.loop2.start;
i.loop2.rate(1,0);
i.loop2.rate(4,1);
i.loop2.rate(2/3,1);
i.loop2.rate(5/4,1);
i.loop2.fx=\distortion;
i.loop2.fxSet(\wet,1/2);
i.loop2.amp(0.01);
i.loop2.fxSet(\filterHz,1440);
i.loop2.fx=nil
i.loop2.amp(0.5);
i.loop2.rate(1);


// stop loopers:

i.loop1.stop;
i.loop2.stop;

```
## MIDI Control:

```SuperCollider

//Docs coming soon...


```






## Synthesizers

INSTRUMENT comes with a group of SynthDefs that you can easily add by running 'Sounds/load-synths.scd';


## Cargado Automático de Sintetizadores

**loadFunction** will read any folder and create a dictionary with SynthDefs inside its internal folder structure.


```SuperCollider

i.synths = i.loadSynths(Platform.userExtensionDir++"/INSTRUMENT/Sounds/SynthDefs/*");

// Multiple hierarchies support.

i.synths.percussion.drums == i.synths.drums
i.synths.percussion.drums.kick == i.synths.kick
i.synths.percussion.drums.kick.kickDeep == i.synths.kickDeep

// choose one Synthdef at random

i.synths.kick.choose.postln;
i.synths.bass.choose.postln;

// a specific SynthDef
i.synths.kick.kickDeep

```


## Using your own Synthdefs

You can use your own Synthdefs. You need to have an **out** parameter for signal routing.

Optionally, you can make them add themselves to the server by putting them inside INSTRUMENT's **Sounds/Synthdef** folder

```SuperCollider

Synthdef(\yourSynthdef, {|out=0,amp=1,freq,gate=1|

	//... your synthesis code
	Out.ar( out, /*...*/ ));

}).store;

```

##### Convenient parameters

- **amp** - for setting amplitude manually or via a sequence
- **gate** useful for retriggering and monophonic synths

- **note**
- **freq**

**NOTE:** you can use note or freq interchangeably. When you sequence notes, both parameters are addressed. **note** must be converted to freq using the **.midicps** method.

You can check currently existing Synthdefs [here](https://github.com/punksnotdev/INSTRUMENT/tree/master/SuperCollider/Sounds/SynthDefs)



###### FX Synthdefs


Only requirements are using **inBus**, **outBus**, **wet**, and **amp** params.

See following example:

```SuperCollider


SynthDef(\reverb, {
	arg
	inBus=0,
	outBus=0,
	wet=0.5,
	room=0.3,
	damp=0.3
	amp=1;

	var sig;
	var targetRoom, targetDamp, lag=0.3;
	var dsp, mix;

	sig = In.ar(inBus) * 1.25;

	dsp = FreeVerb.ar( sig, 1, room, damp );

	mix = (sig * (1-wet)) + (dsp * wet);

	ReplaceOut.ar( outBus, Pan2.ar( mix * amp.linlin(0,1,0,1.5), 0 ) );

}).store;

```
