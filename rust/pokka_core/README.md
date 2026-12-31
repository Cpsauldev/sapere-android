# pokka_core

This is a part of `pokka-core` 1.2.0, by bgub, under the [Apache License 2.0](LICENSE). It comes from the source package of [pokka-tts](https://pypi.org/project/pokka-tts/1.2.0/), because it isn't in crates.io.

What changes from the original:

- Only the code that runs the model on the processor and the tokenizer are here. The graphics backends, the voice encoder, the timestamps, the text frontend, and the lists of voices aren't.
- It uses four threads at most, because the other cores of a phone are slow.
- Two of its tests are less strict: one allows, on PC processors, the same rounding as the one before it, and the other one waits for the threads that other tests use.
