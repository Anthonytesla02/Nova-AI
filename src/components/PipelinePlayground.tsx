import { useEffect, useState } from 'react';
import { motion, AnimatePresence } from 'motion/react';
import { ArrowRight, Check, Play, RotateCcw, ShieldCheck } from 'lucide-react';
import { PLAYGROUND_SCENARIOS, PlaygroundScenario } from '../data/novaContent';
import { NovaCharacterInteractive } from './NovaCharacterInteractive';

export function PipelinePlayground() {
  const [selectedId, setSelectedId] = useState<string>(PLAYGROUND_SCENARIOS[0].id);
  const [activeStageIdx, setActiveStageIdx] = useState<number>(0);
  const [isSimulating, setIsSimulating] = useState<boolean>(false);
  const [approvalStatus, setApprovalStatus] = useState<'idle' | 'approved' | 'cancelled'>('idle');

  const scenario: PlaygroundScenario =
    PLAYGROUND_SCENARIOS.find((s) => s.id === selectedId) ?? PLAYGROUND_SCENARIOS[0];
  const currentStage = scenario.stages[activeStageIdx] ?? scenario.stages[0];

  useEffect(() => {
    setActiveStageIdx(0);
    setIsSimulating(false);
    setApprovalStatus('idle');
  }, [selectedId]);

  useEffect(() => {
    if (!isSimulating) return;
    if (activeStageIdx >= scenario.stages.length - 1) {
      setIsSimulating(false);
      return;
    }
    const timer = window.setTimeout(() => {
      setActiveStageIdx((idx) => Math.min(scenario.stages.length - 1, idx + 1));
    }, 1150);
    return () => window.clearTimeout(timer);
  }, [isSimulating, activeStageIdx, scenario.stages.length]);

  const handleRunSimulation = () => {
    setApprovalStatus('idle');
    setActiveStageIdx(0);
    setIsSimulating(true);
  };

  return (
    <section
      id="playground"
      className="relative border-t border-white/[0.06] py-20 lg:py-28"
    >
      <div className="mx-auto max-w-6xl px-6">
        <div className="mb-10 flex flex-col gap-6 lg:flex-row lg:items-end lg:justify-between">
          <div className="max-w-2xl space-y-3">
            <p className="text-sm font-medium text-[#15DFD2]">
              Interactive Reasoning &amp; Execution Engine
            </p>
            <h2 className="text-3xl font-semibold tracking-tight text-white sm:text-4xl [text-wrap:balance]">
              Watch Nova decompose complex instructions step by step
            </h2>
            <p className="text-base leading-relaxed text-slate-400">
              Select a workflow scenario below and inspect how Groq reasoning, persistent memory,
              adaptive UI recovery, and human-in-the-loop safety gates work together inside{' '}
              <span className="font-mono text-slate-300">NovaCoordinator</span>.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-3 shrink-0">
            <button
              type="button"
              onClick={handleRunSimulation}
              className="inline-flex items-center gap-2 rounded-lg bg-[#09D1F9] px-4 py-2.5 text-sm font-semibold text-[#04101A] transition-transform duration-150 hover:bg-[#22DCFF] active:scale-[0.98] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] whitespace-nowrap shrink-0"
            >
              <Play className="h-4 w-4" aria-hidden="true" />
              {isSimulating ? 'Running Pipeline...' : 'Simulate Execution'}
            </button>
            <button
              type="button"
              onClick={() => {
                setIsSimulating(false);
                setActiveStageIdx(0);
                setApprovalStatus('idle');
              }}
              aria-label="Reset pipeline simulation"
              className="inline-flex items-center gap-1.5 rounded-lg border border-white/10 bg-white/[0.03] px-3.5 py-2.5 text-sm font-medium text-slate-300 transition-colors hover:bg-white/[0.08] hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] whitespace-nowrap shrink-0"
            >
              <RotateCcw className="h-4 w-4" aria-hidden="true" />
              Reset
            </button>
          </div>
        </div>

        {/* Scenario Selector Tabs */}
        <div
          role="tablist"
          aria-label="Nova execution scenarios"
          className="mb-8 inline-flex flex-wrap gap-1 rounded-xl border border-white/[0.08] bg-[#0C121D] p-1"
        >
          {PLAYGROUND_SCENARIOS.map((item) => {
            const active = item.id === selectedId;
            return (
              <button
                key={item.id}
                type="button"
                role="tab"
                aria-selected={active}
                onClick={() => setSelectedId(item.id)}
                className={`rounded-lg px-4 py-2 text-sm font-medium transition-colors whitespace-nowrap shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] ${
                  active
                    ? 'bg-[#15DFD2]/15 text-[#2CEE9D]'
                    : 'text-slate-400 hover:text-slate-100'
                }`}
              >
                {item.label}
              </button>
            );
          })}
        </div>

        {/* Interactive Split Stage */}
        <div className="grid grid-cols-1 gap-8 lg:grid-cols-12 items-stretch">
          {/* Left: Prompt + Stage Stepper */}
          <div className="lg:col-span-7 flex flex-col justify-between rounded-2xl border border-white/[0.08] bg-[#0C121D] p-6 sm:p-8">
            <div className="space-y-6">
              <div className="space-y-2 border-b border-white/[0.07] pb-5">
                <div className="flex flex-wrap items-center gap-2 text-xs text-slate-400">
                  <span className="font-mono text-[#15DFD2]">{scenario.modeLabel}</span>
                  <span aria-hidden="true">·</span>
                  <span>
                    Stage {activeStageIdx + 1} of {scenario.stages.length}
                  </span>
                </div>
                <p className="text-base font-medium text-white sm:text-lg">
                  &ldquo;{scenario.prompt}&rdquo;
                </p>
                <p className="text-xs text-slate-400">
                  Memory context injected:{' '}
                  <span className="text-slate-300">{scenario.memoryReads.join(' · ')}</span>
                </p>
              </div>

              {/* Stage List */}
              <div className="space-y-3">
                {scenario.stages.map((st, idx) => {
                  const isActive = idx === activeStageIdx;
                  const isDone = idx < activeStageIdx;
                  return (
                    <button
                      key={st.id}
                      type="button"
                      onClick={() => {
                        setIsSimulating(false);
                        setActiveStageIdx(idx);
                      }}
                      className={`w-full text-left rounded-xl border p-4 transition-all duration-150 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] ${
                        isActive
                          ? 'border-[#15DFD2]/50 bg-[#15DFD2]/[0.07]'
                          : isDone
                            ? 'border-white/[0.08] bg-white/[0.02]'
                            : 'border-white/[0.06] bg-transparent opacity-75 hover:opacity-100'
                      }`}
                    >
                      <div className="flex items-start justify-between gap-4">
                        <div className="space-y-1">
                          <div className="flex items-center gap-2.5 text-xs font-mono">
                            <span className="tabular-nums text-slate-500">
                              0{idx + 1}.
                            </span>
                            <span className={isActive ? 'text-[#2CEE9D]' : 'text-slate-300'}>
                              {st.stageType}
                            </span>
                            {st.requiresApproval && (
                              <>
                                <span aria-hidden="true" className="text-slate-600">
                                  ·
                                </span>
                                <span className="text-amber-300">Requires User Approval</span>
                              </>
                            )}
                          </div>
                          <h3 className="text-sm font-semibold text-white sm:text-base">
                            {st.title}
                          </h3>
                          <p className="text-sm leading-relaxed text-slate-400">
                            {st.explanation}
                          </p>
                        </div>
                        <span
                          aria-hidden="true"
                          className={`mt-1 inline-flex h-6 w-6 shrink-0 items-center justify-center rounded-full border text-xs ${
                            isDone
                              ? 'border-[#2CEE9D]/50 bg-[#2CEE9D]/15 text-[#2CEE9D]'
                              : isActive
                                ? 'border-[#09D1F9] bg-[#09D1F9]/15 text-[#09D1F9]'
                                : 'border-white/10 text-slate-500'
                          }`}
                        >
                          {isDone ? <Check className="h-3.5 w-3.5" /> : <ArrowRight className="h-3.5 w-3.5" />}
                        </span>
                      </div>
                    </button>
                  );
                })}
              </div>
            </div>
          </div>

          {/* Right: Live Character State + Stage Artifact / Approval Gate */}
          <div className="lg:col-span-5 flex flex-col gap-6 rounded-2xl border border-white/[0.08] bg-[#0C121D] p-6 sm:p-8">
            <div className="flex flex-col items-center border-b border-white/[0.07] pb-5 text-center">
              <NovaCharacterInteractive
                mood={currentStage.avatarMood}
                size={168}
                interactive={true}
              />
              <div className="mt-2 space-y-1">
                <p className="text-xs font-mono text-[#15DFD2]">
                  Character State · {currentStage.avatarMood}
                </p>
                <p className="text-sm font-medium text-white">{currentStage.title}</p>
              </div>
            </div>

            <div className="flex flex-col gap-5">
              <AnimatePresence mode="wait">
                <motion.div
                  key={currentStage.id}
                  initial={{ opacity: 0, y: 8 }}
                  animate={{ opacity: 1, y: 0 }}
                  exit={{ opacity: 0, y: -6 }}
                  transition={{ duration: 0.18, ease: [0.16, 1, 0.3, 1] }}
                  className="space-y-3"
                >
                  <p className="text-xs font-mono text-slate-400">
                    Stage Output / {currentStage.artifactLabel}
                  </p>
                  <pre className="whitespace-pre-wrap rounded-xl border border-white/[0.07] bg-[#070A10] p-4 font-mono text-xs leading-relaxed text-slate-200">
                    {currentStage.artifactValue}
                  </pre>
                </motion.div>
              </AnimatePresence>

              {/* Persistent Pipeline Context & Stage Stepper */}
              <div className="rounded-xl border border-white/[0.07] bg-[#070A10] p-4 space-y-3">
                <div className="flex items-center justify-between text-xs">
                  <span className="font-medium text-slate-300">Pipeline Progress</span>
                  <span className="font-mono text-[#15DFD2] tabular-nums">
                    {activeStageIdx + 1}/{scenario.stages.length}
                  </span>
                </div>
                <div className="flex gap-1.5" aria-hidden="true">
                  {scenario.stages.map((st, idx) => (
                    <div
                      key={st.id}
                      className={`h-1.5 flex-1 rounded-full transition-colors duration-200 ${
                        idx <= activeStageIdx ? 'bg-[#15DFD2]' : 'bg-white/10'
                      }`}
                    />
                  ))}
                </div>
                <div className="space-y-1 pt-1">
                  <p className="text-[11px] font-medium text-slate-400">Active Memory Signals</p>
                  <ul className="space-y-1 text-xs text-slate-300">
                    {scenario.memoryReads.map((m) => (
                      <li key={m} className="truncate">
                        · {m}
                      </li>
                    ))}
                  </ul>
                </div>
              </div>

              {scenario.approvalPreview && currentStage.requiresApproval && (
                <div className="rounded-xl border border-amber-400/25 bg-amber-400/[0.05] p-4 space-y-3">
                  <div className="flex items-center gap-2 text-xs font-semibold text-amber-200">
                    <ShieldCheck className="h-4 w-4 text-amber-300" aria-hidden="true" />
                    External Action Approval Gate
                  </div>
                  <div className="space-y-1 text-xs text-slate-300">
                    <p>
                      <span className="text-slate-500">To:</span>{' '}
                      {scenario.approvalPreview.recipient}
                    </p>
                    <p>
                      <span className="text-slate-500">Subject:</span>{' '}
                      {scenario.approvalPreview.subject}
                    </p>
                  </div>
                  {approvalStatus === 'idle' ? (
                    <div className="flex items-center gap-2 pt-1">
                      <button
                        type="button"
                        onClick={() => setApprovalStatus('approved')}
                        className="rounded-lg bg-[#2CEE9D] px-3 py-1.5 text-xs font-semibold text-[#04101A] transition-colors hover:bg-[#4BF4AE] whitespace-nowrap shrink-0"
                      >
                        Approve &amp; Open Email App
                      </button>
                      <button
                        type="button"
                        onClick={() => setApprovalStatus('cancelled')}
                        className="rounded-lg border border-white/10 px-3 py-1.5 text-xs font-medium text-slate-300 transition-colors hover:bg-white/[0.06] whitespace-nowrap shrink-0"
                      >
                        Cancel Draft
                      </button>
                    </div>
                  ) : (
                    <p className="text-xs font-medium text-[#2CEE9D]">
                      {approvalStatus === 'approved'
                        ? 'Approved: Nova launches Intent.ACTION_SENDTO with the editable draft pre-filled.'
                        : 'Draft cancelled safely without opening external apps.'}
                    </p>
                  )}
                </div>
              )}
            </div>
          </div>
        </div>
      </div>
    </section>
  );
}
