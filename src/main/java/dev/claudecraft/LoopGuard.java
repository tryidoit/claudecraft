package dev.claudecraft;

import java.util.*;

/** Spots a bot that is busy but getting nowhere. Pure logic: feed it one sample a second. */
final class LoopGuard {
  static final int NONE = 0, SOLID_GROUND = 1, OTHER_ACTION = 2, GO_BACK = 3, TELL_AI = 4;
  static final long WINDOW = 45_000, CALM = 300_000;
  private final Set<Long> seen = new HashSet<>();
  private final Map<Long, Integer> abandoned = new HashMap<>();
  private long since = -1, lastTrigger;
  private int level;

  /** cell: coarse position; progressed: something was really achieved; exempt: standing still on purpose */
  int sample(long now, long cell, boolean progressed, boolean exempt) {
    if (since < 0) since = now;
    if (progressed) { since = now; level = 0; abandoned.clear(); seen.clear(); seen.add(cell); return NONE; }
    boolean fresh = seen.add(cell);
    if (exempt || fresh) { since = now; return NONE; }
    if (level > 0 && now - lastTrigger > CALM) level = 0;
    return now - since >= WINDOW ? trigger(now) : NONE;
  }

  /** a block was cracked and then left standing; three times on one block is a loop */
  int abandonedBreak(long now, long block) {
    if (abandoned.merge(block, 1, Integer::sum) < 3) return NONE;
    abandoned.remove(block);
    return trigger(now);
  }

  private int trigger(long now) {
    since = lastTrigger = now;
    level = Math.min(TELL_AI, level + 1);
    int out = level;
    if (level == TELL_AI) level = 0;
    return out;
  }
}
