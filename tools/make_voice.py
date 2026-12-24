#!/usr/bin/env python3
"""Makes the words the app says: app/src/main/assets/voice/words.pcm and words.txt.

    python3 tools/make_voice.py MODEL_DIR [--out app/src/main/assets/voice]

MODEL_DIR holds model.onnx, tokenizer.json and the voice (af_heart.bin) of Kokoro-82M v1.0, an open voice under the
Apache licence, from huggingface.co/onnx-community/Kokoro-82M-v1.0-ONNX. Needs numpy, scipy and onnxruntime.

Everything the app can say is listed here in the voice's own phonetic alphabet. The names of the keys matter most: "B",
"D", "E", "G" and "C" differ in nothing but how they begin. Each of them is one of some hundred takes, the one a phoneme
recogniser told surest from the others through a small speaker and noise, with its consonant made louder and brighter.
CHOSEN says how to make those takes again; another voice would need its own. SpokenPromptsTest checks that everything the
app says can be said with what is here.
"""
import argparse, json, os
import numpy as np
import onnxruntime
from scipy import signal

VOICE = 'af_heart'
RATE = 24000
LOUDNESS = -17.0  # dB below full scale, of the loud part of a word
PEAK = .92

# How a take is brought about: what is said before it. The beginning of a sentence is cut away again.
LEAD = {'right': 'ɹˈIt, %s.', 'left': 'lˈɛft, %s.', 'now': 'nˈW, %s.', 'note': 'ðə nˈOt ɪz, %s.', 'alone': '%s.', 'call': '%s!'}

# The names of the keys: phonemes, what goes before, speed, which of the voice's styles (0: the one for that length), by how
# much the beginning is lifted, in dB, and its treble on top of that, and for how many ms. None: the end is, of "F", which
# is told from "A" and "E" by nothing else.
CHOSEN = {
    'c': ('sˈi', 'alone', 1.0, 0, 4, 3, 60),
    'd': ('dˈi', 'note', 0.88, 0, 8, 6, 45),
    'e': ('ˈi', 'right', 0.9, 120, 4, 6, 60),
    'f': ('ˈɛf', 'right', 1.1, 120, 10, 12, None),
    'g': ('ʤˈi', 'left', 0.9, 0, 4, 3, 60),
    'a': ('ˈA', 'alone', 1.1, 0, 0, 0, 0),
    'b': ('bˈi', 'now', 1.18, 90, 8, 9, 45),
    'c sharp': ('sˈi ʃˈɑɹp', 'right', 0.95, 90, 8, 6, 45),
    'd sharp': ('dˈi ʃˈɑɹp', 'alone', 1.18, 200, 8, 9, 45),
    'f sharp': ('ˈɛf ʃˈɑɹp', 'right', 0.95, 0, 4, 3, 45),
    'g sharp': ('ʤˈi ʃˈɑɹp', 'note', 1.05, 90, 8, 6, 45),
    'a sharp': ('ˈA ʃˈɑɹp', 'call', 1.05, 90, 4, 6, 45),
    'd flat': ('dˈi flˈæt', 'alone', 1.05, 0, 4, 6, 45),
    'e flat': ('ˈi flˈæt', 'alone', 1.18, 200, 0, 0, 0),
    'g flat': ('ʤˈi flˈæt', 'alone', 1.18, 90, 0, 0, 0),
    'a flat': ('ˈA flˈæt', 'alone', 1.18, 200, 0, 0, 0),
    'b flat': ('bˈi flˈæt', 'now', 0.95, 90, 8, 9, 45),
}

NUMBER = {1: 'wˈʌn', 2: 'tˈu', 3: 'θɹˈi', 4: 'fˈɔɹ', 5: 'fˈIv'}
HAND = {'right': 'ɹˈIt', 'left': 'lˈɛft', 'both': 'bˈOθ'}

# The hand comes from its own side as well, and the player waits for what follows it: it is said quickly.
QUICK = {hand: HAND[hand] for hand in HAND}
QUICK.update({'%s %d' % (hand, n): HAND[hand] + ' ' + NUMBER[n] for hand in HAND for n in NUMBER})
QUICK.update({'with %d' % n: 'wɪð ' + NUMBER[n] for n in NUMBER})
QUICK.update({'then %d' % n: 'ðˈɛn ' + NUMBER[n] for n in NUMBER})
QUICK.update({'%d and %d' % (low, high): NUMBER[low] + ' ænd ' + NUMBER[high] for low in NUMBER for high in NUMBER if low < high})
QUICK['hold'] = 'hˈOld'

CALM = {
    'wrong hand': 'ɹˈɔŋ hˈænd', 'wrong finger': 'ɹˈɔŋ fˈɪŋɡəɹ', 'round complete': 'ɹˈWnd kəmplˈit',
    # What is next on the path.
    'step done': 'stˈɛp dˈʌn', 'next': 'nˈɛkst', 'that is every step so far': 'ðæt ɪz ˈɛvɹi stˈɛp sˌO fˈɑɹ', 'letters only': 'lˈɛɾəɹz ˈOnli',
    'finger + key': 'fˈɪŋɡəɹ ænd kˈi', 'both hands': 'bˈOθ hˈændz', 'runs': 'ɹˈʌnz', 'black keys': 'blˈæk kˈiz', 'hold & play': 'hˈOld ænd plˈA',
    'staff notes': 'stˈæf nˈOts', 'staff pairs': 'stˈæf pˈɛɹz', 'bass staff notes': 'bˈAs stˈæf nˈOts', 'rhythm': 'ɹˈɪðəm',
    'scale, right hand': 'skˈAl, ɹˈIt hˈænd', 'scale, left hand': 'skˈAl, lˈɛft hˈænd',
    # Lining the keys up.
    'hold the lowest c': 'hˈOld ðə lˈOəst sˈi', 'now a higher c': 'nˈW ə hˈIəɹ sˈi', 'now a black key': 'nˈW ə blˈæk kˈi',
    "that wasn't a c": 'ðæt wˈʌzᵊnt ə sˈi', 'hold a higher c': 'hˈOld ə hˈIəɹ sˈi', 'hold a black key': 'hˈOld ə blˈæk kˈi',
    'too far apart': 'tˈu fˈɑɹ əpˈɑɹt', 'spacing looks off': 'spˈAsɪŋ lˈʊks ˈɔf', 'depth looks off': 'dˈɛpθ lˈʊks ˈɔf',
    'lined up': 'lˈInd ˈʌp', 'keyboard found': 'kˈibˌɔɹd fˈWnd', "didn't catch that": 'dˈɪdᵊnt kˈæʧ ðˈæt',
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


def steps(x, ms=5):
    """How loud x is, in dB, in steps of ms; and how many samples a step has."""
    n = int(RATE * ms / 1000)
    m = len(x) // n
    return 10 * np.log10((x[:m * n].reshape(m, n) ** 2).mean(1) + 1e-10), n


def phrase(x, last=False):
    """What is said in x without the quiet around it: all of it, or only the last phrase, after the longest pause."""
    db, n = steps(x)
    loud = np.where(db > max(-46, db.max() - 40))[0]
    a, b = loud[0], loud[-1]
    if last:
        pauses = [(after - before, after) for before, after in zip(loud, loud[1:]) if after - before > 6 and (before - a) * 5 > 100 and (b - after) * 5 > 150]
        if not pauses:
            raise ValueError('there is no pause before the last phrase')
        a = max(pauses)[1]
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


def finished(x):
    """At the loudness everything has, without a click at either end, and nowhere too loud."""
    db, _ = steps(x, 20)
    loud = db[db > db.max() - 15]
    x = x * 10 ** ((LOUDNESS - 10 * np.log10((10 ** (loud / 10)).mean())) / 20)
    top = np.abs(x) > .6
    x[top] = np.sign(x[top]) * (.6 + (PEAK - .6) * np.tanh((np.abs(x[top]) - .6) / (PEAK - .6)))
    a, b = int(.003 * RATE), int(.020 * RATE)
    x[:a] *= np.linspace(0, 1, a)
    x[-b:] *= np.linspace(1, 0, b) ** 2
    return x


def words(voice):
    for name, (sounds, lead, speed, style, db, treble, ms) in CHOSEN.items():
        x = voice.say(LEAD[lead] % sounds, speed, style)
        yield name, lifted(phrase(x, last=lead not in ('alone', 'call')), db, treble, ms)
    for name, sounds in QUICK.items():
        yield name, phrase(voice.say(sounds + ',', 1.35))
    for name, sounds in CALM.items():
        yield name, phrase(voice.say(sounds + '.', 1.1))


def main():
    asked = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    asked.add_argument('model')
    asked.add_argument('--out', default=os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'assets', 'voice'))
    asked = asked.parse_args()
    os.makedirs(asked.out, exist_ok=True)
    at, listed, sound = 0, [str(RATE)], []
    for name, x in words(Kokoro(asked.model, VOICE)):
        x = np.round(finished(x) * 32767).astype('<i2')
        listed.append('%s\t%d\t%d' % (name, at, len(x)))
        sound.append(x)
        at += len(x)
    np.concatenate(sound).tofile(os.path.join(asked.out, 'words.pcm'))
    with open(os.path.join(asked.out, 'words.txt'), 'w') as f:
        f.write('\n'.join(listed) + '\n')
    print('%d pieces, %.0f s, %.1f MB' % (len(sound), at / RATE, at * 2 / 1e6))


if __name__ == '__main__':
    main()
