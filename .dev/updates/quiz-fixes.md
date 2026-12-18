# Quiz fixes (T3 quiz screens, `ui/t3quiz/`)

Goosepipe slug: `jlauncher-quiz-fixes` (tasks kb typed english arrow anim send).

## Decisions (quiz-me, 2026-12-18)
1. **Keyboard**: the bottom row (text box + arrow) sits right on top of the keyboard while typing; the question and options
   shrink above it. *(You decide: pad the bar by the IME inset, as `T3NewUpdateFragment` does.)*
2. **Typed text always sends**, without Done:
   - nothing picked → own answer;
   - one pick (single-select) → a note on that pick;
   - multi-select → a separate own answer next to the ticks (server takes picks + customAnswer together, `quizState.ts:96`).
3. **Plain English**: fixed at the source, in the shared quiz-me skill (`My Drive/Agents/skills/quiz-me`): writing rules for
   questions and options. Not in JLauncher or T3 Mod.
4. **Send arrow**: the amber + bubble becomes a red circle with a white pixel arrow pointing right.
   Mockup: `.dev/updates/quiz-fixes-mockups/send-arrow.html`.
   - Tap = answer this question and go to the next; last question = send the quiz.
   - Tap with nothing typed or picked = skip this question and go to the next (last = send).
   - Hold = the actions stack (Mock it up, Shuffle, You decide), with a haptic.
5. **Animation**: "Pop": each pill grows from the arrow's corner with a tiny overshoot, staggered bottom-up, ~250 ms in
   total, once. Mockup: `.dev/updates/quiz-fixes-mockups/pop-animation.html`.
6. **Send**: only the arrow sends: picking the last option and swiping past the last question no longer send. The send
   closes the quiz at once with the "Sent" toast; **no Undo**.

## You decide picks
- Where you land after the close: where the quiz was opened from (as now).
- A send that fails after the quiz has closed: a "Couldn't send" toast; the quiz stays in the Inbox with its answers kept,
  and opening it shows Retry.
- The keyboard's Done key saves the typed answer and hides the keyboard; it never sends (only the arrow sends).
- Jelly Star: arrow stays 46 dp; pills keep their right edges on the arrow's.

## Tasks
- [ ] JLauncher: decisions 1, 2, 4, 5, 6 (QuizPages, QuizSession, QuizLogic, T3QuizFragment) + unit tests for 2 and 6
- [ ] quiz-me skill: plain-English rules (decision 3)
- [ ] Test on the emulator (normal + Jelly Star), fast build to Drive and the PC
