import test from 'node:test';
import assert from 'node:assert/strict';
import {
  APP_CHAPTERS,
  AVATAR_MOOD_META,
  buildFullGuideMarkdown,
  MEMORY_LAYERS,
  PLAYGROUND_SCENARIOS,
  validateEarlyAccessEmail,
  VERBATIM_PROMPTS,
} from './novaContent';

test('PLAYGROUND_SCENARIOS include stages and at least one approval-gated scenario', () => {
  assert.ok(PLAYGROUND_SCENARIOS.length >= 3);
  for (const scenario of PLAYGROUND_SCENARIOS) {
    assert.ok(scenario.stages.length >= 3, `Expected >= 3 stages for ${scenario.id}`);
    assert.ok(scenario.prompt.trim().length > 10);
  }
  const emailScenario = PLAYGROUND_SCENARIOS.find((s) => s.id === 'research-email');
  assert.ok(emailScenario?.approvalPreview);
  assert.equal(emailScenario?.stages.at(-1)?.requiresApproval, true);
});

test('MEMORY_LAYERS covers all 6 required Phase 3 categories', () => {
  const keys = MEMORY_LAYERS.map((m) => m.enumKey);
  assert.deepEqual(keys, [
    'USER_PREFERENCE',
    'PERSONAL_CONTEXT',
    'FREQUENT_APP',
    'PREVIOUS_TASK',
    'SAVED_WORKFLOW',
    'CONVERSATION_CONTEXT',
  ]);
  for (const layer of MEMORY_LAYERS) {
    assert.ok(layer.sampleEntries.length >= 1);
  }
});

test('AVATAR_MOOD_META provides non-empty labels and captions for all moods', () => {
  for (const [mood, meta] of Object.entries(AVATAR_MOOD_META)) {
    assert.ok(meta.label.length > 0, `Empty label for ${mood}`);
    assert.ok(meta.caption.length > 10, `Short caption for ${mood}`);
  }
});

test('validateEarlyAccessEmail rejects empty/malformed emails and accepts valid ones', () => {
  assert.equal(validateEarlyAccessEmail('').valid, false);
  assert.equal(validateEarlyAccessEmail('not-an-email').valid, false);
  assert.equal(validateEarlyAccessEmail('wayomary60@gmail.com').valid, true);
});

test('APP_CHAPTERS include internal workings, Kotlin snippets, and verbatim Groq prompts', () => {
  assert.equal(APP_CHAPTERS.length, 9);
  for (const ch of APP_CHAPTERS) {
    assert.ok(ch.howItWorks.trim().length > 40, `Expected detailed howItWorks in ${ch.id}`);
    assert.ok(ch.codeSnippet.filename.length > 0, `Missing snippet filename in ${ch.id}`);
    assert.ok(ch.codeSnippet.code.trim().length > 30, `Missing snippet code in ${ch.id}`);
  }
  assert.ok(PLAYGROUND_SCENARIOS.some((s) => s.id === 'skydive-copilot'));
  assert.ok(VERBATIM_PROMPTS.mainSystemPrompt.includes('<nova_plan>'));
  assert.ok(VERBATIM_PROMPTS.mainSystemPrompt.includes('<nova_memory>'));
  assert.ok(VERBATIM_PROMPTS.mainSystemPrompt.includes('<nova_action>'));
  assert.ok(VERBATIM_PROMPTS.mainSystemPrompt.includes('CHECK_WEATHER'));
  assert.ok(VERBATIM_PROMPTS.mainSystemPrompt.includes('MANAGE_NOTES_TASKS'));
  assert.ok(VERBATIM_PROMPTS.organizeSummaryPrompt.includes('synthesis engine'));
  assert.ok(VERBATIM_PROMPTS.adaptUiStepPrompt.includes('recovery AutomationStep'));
  assert.ok(VERBATIM_PROMPTS.demoSynthesisPrompt.includes('Demonstration Mode'));
});

test('buildFullGuideMarkdown compiles all chapters, snippets, prompts, and Room v4 schema', () => {
  const md = buildFullGuideMarkdown();
  assert.ok(md.includes('com.nova.assistant'));
  assert.ok(md.includes('<nova_plan>'));
  assert.ok(md.includes('SkydiveEngineHelper'));
  assert.ok(md.includes('skydive_act_on_screen'));
  assert.ok(md.includes('SleepCommandDetector'));
  assert.ok(md.includes('UPDATE_NOTE'));
  assert.ok(md.includes('SkydiveCursorLayer'));
  assert.ok(md.includes(VERBATIM_PROMPTS.organizeSummaryPrompt));
  assert.ok(md.includes(VERBATIM_PROMPTS.adaptUiStepPrompt));
  assert.ok(md.includes('contextual_memories'));
  assert.ok(md.includes('notes_tasks'));
  assert.ok(md.includes('Room DB v4'));
  for (const ch of APP_CHAPTERS) {
    assert.ok(md.includes(ch.title), `Missing chapter ${ch.title}`);
    assert.ok(md.includes(ch.codeSnippet.filename), `Missing snippet ${ch.codeSnippet.filename}`);
  }
});
