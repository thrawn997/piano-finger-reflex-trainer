#!/usr/bin/env python3
"""Makes the words the app says: app/src/main/assets/voice/words.pcm and words.txt.

    python3 tools/make_voice.py MODEL_DIR [--out app/src/main/assets/voice]

MODEL_DIR holds model.onnx, tokenizer.json and the voice (af_heart.bin) of Kokoro-82M v1.0, an open voice under the
Apache licence, from huggingface.co/onnx-community/Kokoro-82M-v1.0-ONNX. Needs numpy, scipy and onnxruntime.

Everything the app can say is listed here. The voice creaks where a word ends or two of them meet, and that is what sounds
rough. It does so in one take and not in another, and least in the middle of a sentence: hence the "i" or "si" after so many of
these, which is not kept. Each piece is a smooth one of dozens of takes, some of hundreds, in which a phoneme recogniser still
found every sound: where the creak is cut off, a "t" or an "f" at the end is easily lost with it.

The names of the keys matter most: "B", "D", "E", "G" and "C" differ in nothing but how they begin. Of their smooth takes each
is one that the recogniser told surely from the others through a small speaker and noise, with its consonant made louder and
brighter. Another voice would need its own takes. SpokenPromptsTest checks that everything the app says can be said with what is
here, and SpeechTest that it does not creak.
"""
import argparse, json, os
import numpy as np
import onnxruntime
from scipy import ndimage, signal

VOICE = 'af_heart'
RATE = 24000
LOUDNESS = -17.0  # dB below full scale, of the loud part of a word
PEAK = .62  # louder than this the app would turn it down itself

# What is said for a piece, in the voice's own phonetic alphabet: what is in brackets is kept of it. How fast; in which of the
# voice's styles (0: the one for that length); and after how many ms the piece is over, faded out before the voice creaks.

# The names of the keys. The last three: by how much the beginning is lifted, in dB, and its treble on top of that, and for how
# many ms. None: the end is, of "F", which is told from "A" and "E" by nothing else, and of which all is kept.
NAMES = {
    'c': ('[sˈi].', 1.12, 0, 390, 7, 7, 45),
    'd': ('tˈu, [dˈi]!', 0.78, 30, 285, 8, 12, 45),
    'e': ('lˈɛft, [ˈi].', 0.9, 90, 295, 5, 5, 50),
    'f': ('ɹˈIt, [ˈɛf].', 1.04, 300, 0, 8, 8, None),
    'g': ('[ʤˈi].', 1.12, 120, 395, 7, 7, 45),
    'a': ('[ˈA]!', 0.97, 0, 400, 0, 0, 0),
    'b': ('[bˈi].', 1.0, 60, 445, 8, 12, 45),
    'c sharp': ('[sˈi ʃˈɑɹp].', 0.97, 0, 535, 9, 7, 35),
    'd sharp': ('[dˈi ʃɑɹp]!', 1.2, 45, 560, 8, 9, 45),
    'f sharp': ('[ˈɛf ʃˈɑɹp]!', 1.04, 90, 620, 8, 9, 45),
    'g sharp': ('[ʤˈi ʃˈɑɹp].', 1.04, 90, 670, 7, 7, 45),
    'a sharp': ('[ˈA ʃˈɑɹp]!', 1.12, 60, 570, 8, 9, 45),
    'd flat': ('[dˈi flˈæt]!', 1.12, 90, 600, 8, 9, 45),
    'e flat': ('[ˈi flˈæt]!', 1.12, 120, 605, 5, 5, 50),
    'g flat': ('[ʤˈi flˈæt].', 1.04, 120, 685, 4, 6, 45),
    'a flat': ('[ˈA flˈæt],', 1.12, 90, 535, 9, 7, 35),
    'b flat': ('[bˈi flˈæt]!', 1.04, 300, 710, 8, 9, 45),
}

# The hand comes from its own side as well, and the player waits for what follows it: it is said quickly.
QUICK = {
    'right': ('[ɹˈIt], ˈi,', 1.2, 90, 290),
    'left': ('[lˈɛft], sˈi.', 1.12, 90, 0),
    'both': ('[bˈOθ], sˈi.', 1.12, 200, 0),
    'back to': ('[bˈæk tʊ],', 1.2, 0, 495),
    'right 1': ('[ɹˈI twˈʌn],', 1.36, 0, 420),
    'right 2': ('[ɹˈI ttˈu],', 1.44, 90, 445),
    'right 3': ('[ɹIt θɹˈi],', 1.28, 60, 560),
    'right 4': ('[ɹˈI tfˈɔɹ],', 1.44, 45, 550),
    'right 5': ('[ɹˈI tfˈIv], ˈi,', 1.36, 130, 570),
    'left 1': ('[lˌɛft wˈʌn],', 1.44, 60, 500),
    'left 2': ('[lˌɛft tˈu],', 1.36, 0, 415),
    'left 3': ('[lˈɛf θɹˈi],', 1.44, 90, 485),
    'left 4': ('[lˌɛft fˈɔɹ],', 1.36, 45, 535),
    'left 5': ('[lˈɛft fˈIv],', 1.36, 60, 580),
    'both 1': ('[bˌOθ wˈʌn],', 1.44, 45, 470),
    'both 2': ('[bˈOθ tˈu],', 1.36, 60, 470),
    'both 3': ('[bˈOθ θɹˈi],', 1.36, 60, 505),
    'both 4': ('[bˈOθ fˈɔɹ],', 1.44, 90, 520),
    'both 5': ('[bˌOθ fˈIv], ˈi,', 1.2, 130, 600),
    'with 1': ('[wɪð wˈʌn],', 1.44, 60, 415),
    'with 2': ('[wɪð tˈu],', 1.44, 45, 475),
    'with 3': ('[wɪθ θɹˈi],', 1.44, 130, 515),
    'with 4': ('[wɪð fˈɔɹ],', 1.44, 45, 465),
    'with 5': ('[wɪð fˈIv],', 1.44, 200, 515),
    'then 1': ('[ðˈɛn wˈʌn],', 1.44, 45, 400),
    'then 2': ('[ðˈɛn tˈu],', 1.44, 45, 490),
    'then 3': ('[ðˈɛn θɹˈi],', 1.44, 200, 595),
    'then 4': ('[ðˈɛn fˈɔɹ],', 1.44, 45, 500),
    'then 5': ('[ðˈɛn fˈIv],', 1.44, 130, 520),
    '1 and 2': ('[wˈʌnəntˈu],', 1.36, 130, 565),
    '1 and 3': ('[wˈʌnən θɹˈi],', 1.36, 45, 530),
    '1 and 4': ('[wˈʌ nən fˈɔɹ], ˈi,', 1.36, 45, 535),
    '1 and 5': ('[wˈʌnən fˈIv],', 1.36, 45, 555),
    '2 and 3': ('[tˈuənd θɹˈi],', 1.36, 60, 570),
    '2 and 4': ('[tˈuən fˈɔɹ],', 1.36, 0, 495),
    '2 and 5': ('[tˈuən fˈIv],', 1.36, 130, 610),
    '3 and 4': ('[θɹˈiənd fˈɔɹ],', 1.36, 45, 620),
    '3 and 5': ('[θɹˈi jən fˈIv], ˈi,', 1.36, 130, 640),
    '4 and 5': ('[fˈɔɹənd fˈIv], ˈi,', 1.28, 75, 685),
    'hold': ('[hˈOld],', 1.2, 90, 465),
}

CALM = {
    'wrong hand': ('[ɹˈɔŋ hˈænd], ˈi,', 1.18, 60, 0),
    'wrong finger': ('[ɹˈɔŋ fˈɪŋɡəɹ], ˈi,', 1.1, 0, 0),
    'round complete': ('[ɹˈWnd kəmplˈit].', 1.1, 200, 845),
    'step done': ('[stˈɛp dʌn], ˈi,', 1.26, 90, 630),
    'next': ('[nˈɛkst].', 1.1, 90, 595),
    'that is every step so far': ('[ðæt ɪ zˈɛvɹi stˈɛp sˌO fˈɑɹ], ˈi,', 1.18, 90, 0),
    'letters only': ('[lˈɛɾəɹzˌOnli], ˈi,', 1.26, 60, 765),
    'finger + key': ('[fˈɪŋɡə ɹən kˈi], ˈi,', 1.26, 90, 0),
    'both hands': ('[bˈOθ hˈændz],', 1.1, 60, 750),
    'runs': ('[ɹˈʌnz].', 1.1, 60, 475),
    'black keys': ('[blˈæk kˈiz]!', 1.1, 60, 725),
    'hold & play': ('[hˈOl dən plˈA], ˈA.', 1.26, 90, 0),
    'staff notes': ('[stˈæf nˌOts], ˈi,', 1.18, 45, 560),
    'staff pairs': ('[stˈæf pˈɛɹz],', 1.04, 60, 790),
    'bass staff notes': ('[bˈAs stˈæf nˈOts], ˈA.', 1.26, 90, 0),
    'rhythm': ('[ɹˈɪðəm].', 1.1, 60, 485),
    'scale, right hand': ('[skˈAl, ɹˈIt hˈænd], ˈi,', 1.18, 45, 0),
    'scale, left hand': ('[skˈAl, lˈɛft hˈænd].', 1.18, 0, 770),
    'hold the lowest c': ('[hˌOld ðə lˈOəst sˈi], ˈA.', 1.18, 0, 850),
    'now a higher c': ('[nˈWə hˌIɚ sˈi], ˈi,', 1.26, 130, 895),
    'now a black key': ('[nˈW wə blˈæk kˈi], ˈA.', 1.18, 60, 0),
    "that wasn't a c": ('[ðæt wˈʌzənə sˈi]!', 1.1, 90, 920),
    'hold a higher c': ('[hˈOldə hˌIɚ sˈi], sˈi.', 1.26, 90, 0),
    'hold a black key': ('[hˈOl də blˈæk kˈi], ˈA.', 1.26, 45, 0),
    'too far apart': ('[tˈu fˈɑɹəpˈɑɹt], ˈA.', 1.26, 90, 715),
    'spacing looks off': ('[spˈAsɪŋ lˈʊk sˈɔf], ˈA.', 1.26, 60, 0),
    'depth looks off': ('[dˈɛpθ lˈʊk sˈɔf], ˈi,', 1.26, 60, 0),
    'lined up': ('[lˈInd ˈʌp],', 1.04, 130, 525),
    'keyboard found': ('[kˈibˌɔɹd fˈWnd], ˈA.', 1.18, 45, 0),
    "didn't catch that": ('[dˈɪdᵊnt kˈæʧ ðˈæt]!', 1.1, 200, 820),
}


class Kokoro:
    def __init__(self, folder, voice):
        self.sounds = json.load(open(os.path.join(folder, 'tokenizer.json')))['model']['vocab']
        self.model = onnxruntime.InferenceSession(os.path.join(folder, 'model.onnx'), providers=['CPUExecutionProvider'])
        self.styles = np.fromfile(os.path.join(folder, voice + '.bin'), dtype=np.float32).reshape(-1, 1, 256)

    def say(self, phonemes, speed, style=0):
        ids = [self.sounds[c] for c in phonemes]
        return self.model.run(None, {'input_ids': np.array([[0, *ids, 0]], dtype=np.int64), 'style': self.styles[style or len(ids)],
                                     'speed': np.array([speed], dtype=np.float32)})[0].reshape(-1).astype(np.float64)

    def piece(self, said, speed, style, ends, fade):
        """What is in brackets of what is said, until it ends: over the last [fade] seconds before that it fades. 0: all of it."""
        before, rest = said.split('[')
        kept, after = rest.split(']')
        x = phrase(self.say(before + kept + after, speed, style), last=bool(before), first=len(after) > 1)
        if ends:
            x = x[:int(ends / 1000 * RATE)]
            k = min(int(fade * RATE), len(x) // 3)
            x[-k:] *= np.cos(np.linspace(0, np.pi / 2, k)) ** 1.5
        return x


def steps(x, ms=5):
    """How loud x is, in dB, in steps of ms; and how many samples a step has."""
    n = int(RATE * ms / 1000)
    m = len(x) // n
    return 10 * np.log10((x[:m * n].reshape(m, n) ** 2).mean(1) + 1e-10), n


def phrase(x, last=False, first=False):
    """What is said in x without the quiet around it: all of it, or only what comes after its longest pause, or before that."""
    db, n = steps(x)
    loud = np.where(db > max(-46, db.max() - 40))[0]
    a, b = loud[0], loud[-1]
    if last or first:
        least = 150 if last else 100
        pauses = [(after - before, before, after) for before, after in zip(loud, loud[1:]) if after - before > 6 and (before - a) * 5 > 100 and (b - after) * 5 > least]
        if not pauses:
            raise ValueError('there is no pause in it')
        if last:
            a = max(pauses)[2]
        else:
            b = max(pauses)[1]
    return x[max(0, a * n - int(.012 * RATE)):(b + 1) * n + int(.025 * RATE)]


def lifted(x, db, treble, ms):
    """x with its first ms, from where it is under way, louder by db and with that much more treble. None: what comes after its vowel."""
    loud, n = steps(x)
    slide = int(.03 * RATE)
    how = np.zeros(len(x))
    if ms is None:
        over = (int(np.nonzero(loud > loud.max() - 6)[0][-1]) + 1) * n
        how[over:] = 1
        how[over - slide:over] = np.linspace(0, 1, slide)
    else:
        begun = int(np.argmax(loud > loud.max() - 6)) * n
        end = min(len(x), begun + int(ms / 1000 * RATE))
        how[:end] = 1
        how[end:end + slide] = np.linspace(1, 0, len(how[end:end + slide]))
    y = x * (1 + how * (10 ** (db / 20) - 1))
    high = signal.sosfilt(signal.butter(1, 2500, 'high', fs=RATE, output='sos'), y)
    return y + high * how * (10 ** (treble / 20) - 1)


def limited(x, slide):
    """x with nothing in it louder than PEAK: it is turned down for as long as something is, and in the slide seconds before it and after."""
    reach = int(slide * RATE)
    down = np.minimum(1, PEAK / np.maximum(np.abs(x), 1e-9))
    down = np.pad(ndimage.minimum_filter1d(down, 2 * reach + 1), reach, 'edge')
    weights = np.hanning(2 * reach + 3)[1:-1]
    return x * np.convolve(down, weights / weights.sum(), 'valid')


def finished(x, slide):
    """At the loudness everything has, nowhere too loud, and without a click at either end."""
    for _ in range(3):
        db, _n = steps(x, 20)
        loud = db[db > db.max() - 15]
        x = limited(x * 10 ** ((LOUDNESS - 10 * np.log10((10 ** (loud / 10)).mean())) / 20), slide)
    a, b = int(.003 * RATE), int(.012 * RATE)
    x[:a] *= np.linspace(0, 1, a)
    x[-b:] *= np.linspace(1, 0, b)
    return x


def words(voice):
    # What is too loud is turned down slowly, which leaves the voice as smooth as it was. In a name it is done quickly: slowly, the
    # consonant would be turned down with the loud beginning of the vowel after it.
    for name, (said, speed, style, ends, db, treble, ms) in NAMES.items():
        yield name, finished(lifted(voice.piece(said, speed, style, ends, .07), db, treble, ms), .008)
    for name, (said, speed, style, ends) in QUICK.items():
        yield name, finished(voice.piece(said, speed, style, ends, .04), .04)
    for name, (said, speed, style, ends) in CALM.items():
        yield name, finished(voice.piece(said, speed, style, ends, .07), .04)


def main():
    asked = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    asked.add_argument('model')
    asked.add_argument('--out', default=os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'assets', 'voice'))
    asked = asked.parse_args()
    os.makedirs(asked.out, exist_ok=True)
    at, listed, sound = 0, [str(RATE)], []
    for name, x in words(Kokoro(asked.model, VOICE)):
        x = np.round(x * 32767).astype('<i2')
        listed.append('%s\t%d\t%d' % (name, at, len(x)))
        sound.append(x)
        at += len(x)
    np.concatenate(sound).tofile(os.path.join(asked.out, 'words.pcm'))
    with open(os.path.join(asked.out, 'words.txt'), 'w') as f:
        f.write('\n'.join(listed) + '\n')
    print('%d pieces, %.0f s, %.1f MB' % (len(sound), at / RATE, at * 2 / 1e6))


if __name__ == '__main__':
    main()
