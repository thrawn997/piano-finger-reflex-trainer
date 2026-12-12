package com.pianoreflex.trainer;

import com.pianoreflex.trainer.TrainerAudioStore.Rep;
import java.util.List;

/** What the copies of the history and of the diagnostic record need from the screen they are made on. */
interface BackupHost {
  /** Tells the player something in a line, wherever they are looking. */
  void snack(String msg);

  /** Every press saved so far, oldest first. */
  List<Rep> history();

  /** Presses read from a file have been merged into the history: this many were new. */
  void imported(int added);

  DiagnosticReport diagnosticReport();

  String diagnosticHeader();
}
