// Engine_Mar.sc - Motor de umi v5.6 (versión simple)
// Cadena de señal: cada nota sale al bus de su personaje -> pasa por SU
// filtro persistente (los tres comparten el mismo corte) -> salida de
// hardware. El viento va aparte, directo a la salida.
// Tucker: cuatro timbres de un disparo (Dream / Bell / Gauss / Astro).
// Astro (v5.6): voz y "pozo" de astrolabio (reverb FDN con giro de
// -12 st en el feedback); el pozo sale a boatBus, asi pasa por el filtro.
// Mobba: un timbre (Pulse con sub). Lea (K2): voz Blip sostenida.
// La versión anterior (legato, Bit Crusher, Tape, más timbres) quedó en
// Engine_Mar_v5.4_respaldo.sc.
Engine_Mar : CroneEngine {
    var <windSynth;
    var <windGroup, <noteGroup, <filterGroup, <pozoGroup;

    var boatSynthNames;

    var boatBus, whaleBus, birdBus, astroBus;
    var astroUltima = 220;
    var filterCutoffBus;
    var leaSoloFreqBus;

    var leaSoloSynth;

    *new { arg context, doneCallback;
        ^super.new(context, doneCallback);
    }

    alloc {
        noteGroup = Group.new(context.xg);
        pozoGroup = Group.after(noteGroup);
        filterGroup = Group.after(pozoGroup);
        windGroup = Group.after(filterGroup);

        boatSynthNames = [\boatDream, \boatFM, \boatLFGauss, \boatAstro];

        boatBus = Bus.audio(context.server, 2);
        whaleBus = Bus.audio(context.server, 2);
        birdBus = Bus.audio(context.server, 2);
        astroBus = Bus.audio(context.server, 2);

        filterCutoffBus = Bus.control(context.server, 1);
        leaSoloFreqBus = Bus.control(context.server, 1);

        filterCutoffBus.set(3000);
        leaSoloFreqBus.set(440);

        // --- RUIDO DE VIENTO LEVE (sin filtrar, directo a hardware) ---
        SynthDef(\marWind, {
            arg out=0, amp=0.02, freq=400;
            var noise, filtered;
            noise = WhiteNoise.ar(amp);
            filtered = BPF.ar(noise, Lag.kr(freq, 0.5), 0.3);
            Out.ar(out, filtered ! 2);
        }).add;

        // ============================================================
        // TUCKER (barco): Dream / Bell / Gauss
        // ============================================================
        // "Dream": el barco del primer Mar (VarSaw angosta, filtro que
        // sigue a la nota).
        SynthDef(\boatDream, {
            arg out=0, freq=440, amp=0.3, release=0.4;
            var env, sig;
            env = EnvGen.kr(Env.perc(0.01, release), doneAction: 2);
            sig = VarSaw.ar(freq, 0, 0.2);
            sig = LPF.ar(sig, freq * 3);
            Out.ar(out, (sig * env * amp) ! 2);
        }).add;

        SynthDef(\boatFM, {
            arg out=0, freq=440, amp=0.3, release=0.4;
            var env, idxEnv, sig, modFreq;
            env = EnvGen.kr(Env.perc(0.01, release), doneAction: 2);
            // el índice de modulación decae más rápido que la
            // amplitud: el brillo-que-se-apaga de una campana FM.
            idxEnv = EnvGen.kr(Env.perc(0.005, release * 0.6));
            modFreq = freq * 1.4; // ratio inarmónico, timbre de campana
            sig = SinOsc.ar(freq + (SinOsc.ar(modFreq) * modFreq * idxEnv * 3));
            Out.ar(out, (sig * env * amp * 0.7) ! 2);
        }).add;

        SynthDef(\boatLFGauss, {
            arg out=0, freq=440, amp=0.3, release=0.4;
            var env, sig, dur;
            env = EnvGen.kr(Env.perc(0.01, release), doneAction: 2);
            dur = (1 / freq).clip(0.0001, 1);
            sig = LFGauss.ar(dur, 0.15, 0, 1, 0, loop: 1);
            sig = HPF.ar(sig, 20);
            Out.ar(out, (sig * env * amp) ! 2);
        }).add;

        // "Astro": la voz de astrolabio (seno + 2do/3er armonico leves),
        // va a astroBus -> pozo. Valores por defecto de astrolabio.
        SynthDef(\boatAstro, {
            arg out=0, freq=440, desde=440, amp=0.3, release=0.9, pan=0,
                atk=0.004, h2=0.04;
            var env, sig;
            env = EnvGen.ar(Env.perc(atk, release, 1, -5), doneAction: 2);
            sig = SinOsc.ar(freq) + SinOsc.ar(freq * 2, 0, h2) + SinOsc.ar(freq * 3, 0, h2 * h2 * 0.5);
            sig = LeakDC.ar(sig) * env * amp * AmpCompA.kr(freq, 60);
            Out.ar(out, Pan2.ar(sig, pan));
        }).add;

        // Pozo de astrolabio: FDN de 4 lineas, Hadamard, giro y polvo.
        SynthDef(\astroPozo, {
            arg in, out, mezcla = 0.55, decay = 0.9, luz = 2400, tamano = 1, abre = 0.4,
                giro = -12, giro_mezcla = 0.2, polvo = 0;
            var seco, g, entrada, tiempos, fb, m, lineas, girada, mojado, medio, lado;
            seco = In.ar(in, 2);
            g = decay;
            entrada = seco;
            tiempos = [0.0531, 0.0677, 0.0839, 0.1013] * tamano;
            fb = LocalIn.ar(4);
            m = [
                fb[0] + fb[1] + fb[2] + fb[3],
                fb[0] - fb[1] + fb[2] - fb[3],
                fb[0] + fb[1] - fb[2] - fb[3],
                fb[0] - fb[1] - fb[2] + fb[3]
            ] * 0.5;
            lineas = 4.collect { |i|
                var x = (entrada[i % 2] * 0.6) + (m[i] * g);
                x = DelayC.ar(x, 0.5,
                    tiempos[i] + SinOsc.kr(0.07 + (i * 0.031), i, 0.0021) - ControlDur.ir);
                LPF.ar(x, luz)
            };
            girada = PitchShift.ar((lineas[0] + lineas[3]) * 0.5, 0.18, giro.midiratio, 0.002, 0.03);
            lineas[1] = (lineas[1] * (1 - giro_mezcla)) + (girada * giro_mezcla);
            lineas = lineas.collect { |x|
                var c = Latch.ar(x, Impulse.ar(polvo.linexp(0, 1, 30000, 2200)));
                c = c.round(2 ** polvo.linlin(0, 1, -14, -4));
                x + ((c - x) * polvo)
            };
            LocalOut.ar(lineas.collect { |x| LeakDC.ar(x).softclip });
            medio = (lineas[0] + lineas[1] + lineas[2] + lineas[3]) * 0.35;
            lado = (lineas[0] + lineas[2] - lineas[1] - lineas[3]) * 0.35 * abre;
            mojado = [medio + lado, medio - lado];
            Out.ar(out, (seco * (1 - mezcla)) + (mojado * mezcla));
        }).add;

        // ============================================================
        // MOBBA (ballena): Pulse con sub
        // ============================================================
        SynthDef(\whalePulse, {
            arg out=0, freq=110, amp=0.5, release=0.8;
            var env, sig, sub;
            env = EnvGen.kr(Env.perc(0.05, release), doneAction: 2);
            sig = Pulse.ar(freq, 0.4);
            sub = SinOsc.ar(freq / 2) * 0.5;
            sig = LPF.ar(sig + sub, freq * 1.5);
            Out.ar(out, (sig * env * amp) ! 2);
        }).add;

        // ============================================================
        // LEA (solo de K2): voz Blip sostenida, propia
        // ============================================================
        SynthDef(\birdBlipSustain, {
            arg out=0, freqBus=0, amp=0.5, glideTime=0.1, gate=1, release=0.2;
            var env, freq, sig;
            freq = Lag.kr(In.kr(freqBus), glideTime);
            env = EnvGen.kr(Env.asr(0.02, 1, release), gate, doneAction: 2);
            sig = Blip.ar(freq, 6, 0.3);
            sig = HPF.ar(sig, 500);
            Out.ar(out, (sig * env * amp) ! 2);
        }).add;

        // ============================================================
        // FILTRO PERSISTENTE POR PERSONAJE
        // ============================================================
        SynthDef(\entityFilter, {
            arg inBus=0, outBus=0, cutoffBus=0;
            var sig, cutoff;
            cutoff = In.kr(cutoffBus).lag(0.05).clip(100, 5000);
            sig = In.ar(inBus, 2);
            sig = RLPF.ar(sig, cutoff, 0.5);
            Out.ar(outBus, sig);
        }).add;

        context.server.sync;

        windSynth = Synth(\marWind, [\amp, 0.015, \freq, 300], target: windGroup);

        Synth(\astroPozo, [\in, astroBus, \out, boatBus], target: pozoGroup);

        // Filtros persistentes, uno por personaje, todos leyendo el
        // mismo cutoffBus, directo a la salida de hardware.
        Synth(\entityFilter, [\inBus, boatBus, \outBus, 0, \cutoffBus, filterCutoffBus], target: filterGroup);
        Synth(\entityFilter, [\inBus, whaleBus, \outBus, 0, \cutoffBus, filterCutoffBus], target: filterGroup);
        Synth(\entityFilter, [\inBus, birdBus, \outBus, 0, \cutoffBus, filterCutoffBus], target: filterGroup);

        // --- NOTA DE TUCKER: freq, amp, synth_idx (1-3), release ---
        this.addCommand("boat_note", "ffff", { arg msg;
            var freq = msg[1].clip(20, 20000);
            var amp = msg[2].clip(0, 1);
            var idx = msg[3].round.asInteger.clip(1, boatSynthNames.size);
            var release = msg[4].clip(0.02, 4.0);
            if (idx == 4) {
                // Astro: cola de astrolabio (0.9 s con el release 0.4 de Tucker)
                Synth(\boatAstro, [\out, astroBus, \freq, freq, \amp, amp * 1.6,
                    \release, (release * 2.25).clip(0.05, 4.0), \pan, 0.3.rand2], target: noteGroup);
            } {
                Synth(boatSynthNames[idx - 1], [\out, boatBus, \freq, freq, \amp, amp, \release, release], target: noteGroup);
            };
        });

        // --- NOTA DE MOBBA: freq, amp, release ---
        this.addCommand("whale_note", "fff", { arg msg;
            var freq = msg[1].clip(20, 20000);
            var amp = msg[2].clip(0, 1);
            var release = msg[3].clip(0.02, 4.0);
            Synth(\whalePulse, [\out, whaleBus, \freq, freq, \amp, amp, \release, release], target: noteGroup);
        });

        this.addCommand("set_wind", "ff", { arg msg;
            var amp = msg[1].clip(0, 1);
            var freq = msg[2].clip(20, 20000);
            windSynth.set(\amp, amp, \freq, freq);
        });

        // --- SOLO DE LEA (K2): voz Blip sostenida, enrutada a birdBus ---
        this.addCommand("set_lea_solo", "ff", { arg msg;
            var onOff = msg[1] > 0;
            var release = msg[2].clip(0.05, 6.0);
            if (onOff) {
                if (leaSoloSynth.notNil) { leaSoloSynth.set(\gate, 0); };
                leaSoloSynth = Synth(\birdBlipSustain, [\out, birdBus, \freqBus, leaSoloFreqBus, \release, release], target: noteGroup);
            } {
                if (leaSoloSynth.notNil) {
                    leaSoloSynth.set(\gate, 0);
                    leaSoloSynth = nil;
                };
            };
        });

        this.addCommand("lea_solo_freq", "f", { arg msg;
            leaSoloFreqBus.set(msg[1].clip(20, 20000));
        });

        this.addCommand("set_filter_cutoff", "f", { arg msg;
            filterCutoffBus.set(msg[1].clip(100, 5000));
        });
    }

    free {
        noteGroup.free;
        pozoGroup.free;
        filterGroup.free;
        windGroup.free;
        boatBus.free;
        whaleBus.free;
        birdBus.free;
        astroBus.free;
        filterCutoffBus.free;
        leaSoloFreqBus.free;
    }
}
