import { FormEvent, useEffect, useRef, useState } from 'react';
import { motion } from 'motion/react';
import { ArrowDownRight, CheckCircle2, Download, X } from 'lucide-react';
import {
  APP_CHAPTERS,
  AVATAR_MOOD_META,
  AvatarMood,
  validateEarlyAccessEmail,
  VERBATIM_PROMPTS,
} from './data/novaContent';
import { NovaCharacterInteractive } from './components/NovaCharacterInteractive';
import { PipelinePlayground } from './components/PipelinePlayground';
import {
  ArchitectureAndGuide,
  triggerGuideDownload,
} from './components/ArchitectureAndGuide';

const HERO_MOODS: AvatarMood[] = [
  'IDLE',
  'LISTENING',
  'THINKING',
  'SPEAKING',
  'RECORDING',
  'OFFLINE',
];

const HOTSPOTS = [
  { label: 'Look Upper-Right', x: 0.72, y: -0.62 },
  { label: 'Look Left', x: -0.78, y: 0.04 },
  { label: 'Look Down-Right', x: 0.65, y: 0.56 },
];

export default function App() {
  const [heroMood, setHeroMood] = useState<AvatarMood>('IDLE');
  const [lookTarget, setLookTarget] = useState<{ x: number; y: number } | null>(null);
  const [guideOpen, setGuideOpen] = useState(false);

  const [emailInput, setEmailInput] = useState('');
  const [formState, setFormState] = useState<{
    status: 'idle' | 'error' | 'success';
    message: string;
  }>({ status: 'idle', message: '' });

  const stageRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && guideOpen) {
        setGuideOpen(false);
      }
    };
    window.addEventListener('keydown', handleKey);
    return () => window.removeEventListener('keydown', handleKey);
  }, [guideOpen]);

  const handleStageMouseMove = (e: React.MouseEvent<HTMLDivElement>) => {
    const rect = stageRef.current?.getBoundingClientRect();
    if (!rect) return;
    const relX = ((e.clientX - rect.left) / rect.width - 0.5) * 2;
    const relY = ((e.clientY - rect.top) / rect.height - 0.44) * 2;
    setLookTarget({
      x: Math.max(-0.85, Math.min(0.85, relX)),
      y: Math.max(-0.7, Math.min(0.7, relY)),
    });
  };

  const handleEmailSubmit = (e: FormEvent) => {
    e.preventDefault();
    const check = validateEarlyAccessEmail(emailInput);
    if (!check.valid) {
      setFormState({ status: 'error', message: check.message });
      return;
    }
    setFormState({ status: 'success', message: check.message });
    setEmailInput('');
  };

  const activeMoodMeta = AVATAR_MOOD_META[heroMood];

  return (
    <div className="min-h-screen bg-[#06090F] text-slate-100">
      {/* Sticky 3-Zone Top Bar Contract */}
      <header className="sticky top-0 z-40 border-b border-white/[0.07] bg-[#06090F]/85 backdrop-blur-md">
        <div className="mx-auto flex max-w-6xl items-center justify-between gap-8 px-6 py-4">
          <a
            href="#top"
            className="font-display text-xl font-bold tracking-tight text-white whitespace-nowrap shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2]"
          >
            Nova
          </a>

          <nav
            aria-label="Primary navigation"
            className="hidden md:flex items-center gap-7 text-sm font-medium text-slate-300"
          >
            <a
              href="#playground"
              className="transition-colors hover:text-white whitespace-nowrap shrink-0"
            >
              Playground
            </a>
            <a
              href="#architecture"
              className="transition-colors hover:text-white whitespace-nowrap shrink-0"
            >
              Architecture
            </a>
            <a
              href="#guide"
              className="transition-colors hover:text-white whitespace-nowrap shrink-0"
            >
              App Guide
            </a>
            <a
              href="#build"
              className="transition-colors hover:text-white whitespace-nowrap shrink-0"
            >
              APK Build
            </a>
          </nav>

          <div className="shrink-0">
            <button
              type="button"
              onClick={() => setGuideOpen(true)}
              className="rounded-lg bg-[#09D1F9] px-4 py-2 text-sm font-semibold text-[#04101A] transition-colors hover:bg-[#22DCFF] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] whitespace-nowrap shrink-0"
            >
              Read Full Guide
            </button>
          </div>
        </div>
      </header>

      <main id="top">
        {/* Hero Section */}
        <section className="relative overflow-hidden py-16 lg:py-24">
          {/* Subtle atmospheric backdrop gradient */}
          <div
            aria-hidden="true"
            className="pointer-events-none absolute -top-28 right-1/4 h-[520px] w-[520px] rounded-full bg-[#15DFD2]/[0.08] blur-[130px] nova-float-slow"
          />

          <div className="mx-auto grid max-w-6xl grid-cols-1 gap-12 px-6 lg:grid-cols-12 items-stretch">
            {/* Hero Editorial Copy */}
            <motion.div
              initial={{ opacity: 0, y: 12 }}
              animate={{ opacity: 1, y: 0 }}
              transition={{ duration: 0.45, ease: [0.16, 1, 0.3, 1] }}
              className="lg:col-span-6 flex flex-col justify-center space-y-7"
            >
              <div className="flex flex-wrap items-center gap-2 text-xs sm:text-sm text-slate-400">
                <span className="text-[#15DFD2] font-medium">Kotlin &amp; Jetpack Compose</span>
                <span aria-hidden="true">·</span>
                <span>Groq Reasoning</span>
                <span aria-hidden="true">·</span>
                <span>Accessibility Automation</span>
              </div>

              <h1
                className="font-display font-bold tracking-tight text-white [text-wrap:balance]"
                style={{ fontSize: 'clamp(2.35rem, 4.3vw, 3.75rem)', lineHeight: 1.07 }}
              >
                An expressive AI companion living on your Android screen.
              </h1>

              <p className="max-w-xl text-base sm:text-lg leading-relaxed text-slate-300">
                Nova pairs fast Groq task planning and six-layer contextual memory with a
                physics-driven 2.5D floating character. Teach workflows by demonstration, automate
                multi-step research into verified email drafts, and launch hands-free actions even
                when offline.
              </p>

              <div className="flex flex-wrap items-center gap-4 pt-1">
                <a
                  href="#playground"
                  className="inline-flex items-center gap-2 rounded-lg bg-[#09D1F9] px-5 py-3 text-sm font-semibold text-[#04101A] transition-transform duration-150 hover:bg-[#22DCFF] active:scale-[0.98] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] whitespace-nowrap shrink-0"
                >
                  Try Interactive Engine
                  <ArrowDownRight className="h-4 w-4" aria-hidden="true" />
                </a>
                <button
                  type="button"
                  onClick={triggerGuideDownload}
                  className="inline-flex items-center gap-2 rounded-lg border border-white/15 bg-white/[0.03] px-5 py-3 text-sm font-medium text-slate-200 transition-colors hover:bg-white/[0.08] hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] whitespace-nowrap shrink-0"
                >
                  <Download className="h-4 w-4" aria-hidden="true" />
                  Download App Guide
                </button>
              </div>
            </motion.div>

            {/* Right Column: Live Interactive Character & Gaze Sandbox */}
            <motion.div
              ref={stageRef}
              onMouseMove={handleStageMouseMove}
              onMouseLeave={() => setLookTarget(null)}
              initial={{ opacity: 0, scale: 0.97 }}
              animate={{ opacity: 1, scale: 1 }}
              transition={{ duration: 0.5, ease: [0.16, 1, 0.3, 1] }}
              className="lg:col-span-6 relative flex flex-col justify-between overflow-hidden rounded-2xl border border-white/[0.09] bg-[#0C121D] p-6 sm:p-8"
            >
              {/* Subtle top specular scan shimmer */}
              <div
                aria-hidden="true"
                className="pointer-events-none absolute top-0 left-0 h-[1px] w-1/2 bg-gradient-to-r from-transparent via-[#15DFD2]/60 to-transparent nova-scan-sweep"
              />

              <div className="flex flex-col gap-1.5 border-b border-white/[0.07] pb-4 sm:flex-row sm:items-center sm:justify-between sm:gap-4">
                <div>
                  <p className="text-sm font-semibold text-white">Live Character Sandbox</p>
                  <p className="text-xs text-slate-400">
                    Move cursor across stage to guide gaze, or tap Nova to bounce
                  </p>
                </div>
                <span className="font-mono text-xs text-[#2CEE9D] shrink-0">
                  {activeMoodMeta.badgeText}
                </span>
              </div>

              {/* Centerpiece Character */}
              <div className="my-4 flex flex-col items-center justify-center">
                <NovaCharacterInteractive
                  mood={heroMood}
                  size={236}
                  lookTarget={lookTarget}
                  interactive={true}
                />

                {/* Tap Look Hotspots */}
                <div className="mt-2 flex flex-wrap items-center justify-center gap-2">
                  {HOTSPOTS.map((spot) => (
                    <button
                      key={spot.label}
                      type="button"
                      onClick={() => setLookTarget({ x: spot.x, y: spot.y })}
                      className="rounded-md border border-white/[0.08] bg-[#070A10] px-2.5 py-1 text-xs font-medium text-slate-300 transition-colors hover:border-[#15DFD2]/50 hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] whitespace-nowrap shrink-0"
                    >
                      {spot.label}
                    </button>
                  ))}
                  {lookTarget && (
                    <button
                      type="button"
                      onClick={() => setLookTarget(null)}
                      className="rounded-md border border-white/[0.08] px-2.5 py-1 text-xs text-slate-400 hover:text-white whitespace-nowrap shrink-0"
                    >
                      Center Gaze
                    </button>
                  )}
                </div>
              </div>

              {/* State Switcher Controls */}
              <div className="space-y-3 border-t border-white/[0.07] pt-4">
                <div className="flex flex-wrap gap-1 rounded-xl border border-white/[0.07] bg-[#070A10] p-1">
                  {HERO_MOODS.map((m) => {
                    const selected = heroMood === m;
                    return (
                      <button
                        key={m}
                        type="button"
                        onClick={() => setHeroMood(m)}
                        className={`flex-1 rounded-lg px-2.5 py-1.5 text-xs font-medium transition-colors whitespace-nowrap shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] ${
                          selected
                            ? 'bg-[#15DFD2]/18 text-[#2CEE9D]'
                            : 'text-slate-400 hover:text-slate-100'
                        }`}
                      >
                        {AVATAR_MOOD_META[m].label}
                      </button>
                    );
                  })}
                </div>
                <p className="text-xs leading-relaxed text-slate-400">
                  {activeMoodMeta.caption}
                </p>
              </div>
            </motion.div>
          </div>

          {/* Full-Width Key Capabilities Strip Below Hero Split */}
          <div className="mx-auto mt-12 max-w-6xl px-6">
            <div className="grid grid-cols-1 gap-px overflow-hidden rounded-2xl border border-white/[0.08] bg-white/[0.07] sm:grid-cols-2 lg:grid-cols-4">
              <div className="bg-[#0C121D] p-5 space-y-1">
                <p className="font-mono text-sm font-semibold text-white tabular-nums">6 Memory Layers</p>
                <p className="text-xs text-slate-400">
                  Preferences, personal facts, apps, tasks, workflows &amp; threads in Room v3
                </p>
              </div>
              <div className="bg-[#0C121D] p-5 space-y-1">
                <p className="font-mono text-sm font-semibold text-white tabular-nums">7 Plan Stages</p>
                <p className="text-xs text-slate-400">
                  Chained web research, synthesis, skill execution &amp; approval gates
                </p>
              </div>
              <div className="bg-[#0C121D] p-5 space-y-1">
                <p className="font-mono text-sm font-semibold text-white tabular-nums">2.5D Gaze Physics</p>
                <p className="text-xs text-slate-400">
                  Tracks tap coordinates, scroll direction &amp; spring-damped overlay flings
                </p>
              </div>
              <div className="bg-[#0C121D] p-5 space-y-1">
                <p className="font-mono text-sm font-semibold text-white tabular-nums">AES-256-GCM Keys</p>
                <p className="text-xs text-slate-400">
                  Encrypted Groq credentials on device with Codemagic CI secret injection
                </p>
              </div>
            </div>
          </div>
        </section>

        <PipelinePlayground />

        <ArchitectureAndGuide onOpenFullGuideModal={() => setGuideOpen(true)} />

        {/* Section: Codemagic APK Build & Companion Updates */}
        <section id="build" className="border-t border-white/[0.06] py-20 lg:py-24">
          <div className="mx-auto grid max-w-6xl grid-cols-1 gap-10 px-6 lg:grid-cols-12 items-stretch">
            <div className="lg:col-span-7 flex flex-col justify-between rounded-2xl border border-white/[0.08] bg-[#0C121D] p-6 sm:p-8 space-y-6">
              <div className="space-y-2">
                <p className="text-sm font-medium text-[#15DFD2]">Build &amp; Install on Android</p>
                <h2 className="text-2xl font-semibold text-white sm:text-3xl">
                  Ship your own APK via Codemagic.io
                </h2>
                <p className="text-sm leading-relaxed text-slate-400">
                  The repository includes ready-to-run Gradle 8.9 and Codemagic workflows for both
                  debug testing and R8-minified production releases.
                </p>
              </div>

              <ol className="space-y-3 text-sm text-slate-300">
                <li className="flex gap-3">
                  <span className="font-mono text-xs text-[#15DFD2] tabular-nums mt-0.5">01.</span>
                  <span>
                    Push the repository to GitHub, GitLab, or Bitbucket with{' '}
                    <code className="font-mono text-slate-200">codemagic.yaml</code>.
                  </span>
                </li>
                <li className="flex gap-3">
                  <span className="font-mono text-xs text-[#15DFD2] tabular-nums mt-0.5">02.</span>
                  <span>
                    Run workflow <code className="font-mono text-slate-200">nova-android-debug</code>{' '}
                    to execute all 6 JVM unit test suites and assemble{' '}
                    <code className="font-mono text-slate-200">app-debug.apk</code>.
                  </span>
                </li>
                <li className="flex gap-3">
                  <span className="font-mono text-xs text-[#15DFD2] tabular-nums mt-0.5">03.</span>
                  <span>
                    Install the APK, enjoy the animated character splash, grant Microphone / Overlay /
                    Accessibility permissions in Setup, and configure your Groq API key.
                  </span>
                </li>
              </ol>
            </div>

            <div className="lg:col-span-5 flex flex-col justify-between rounded-2xl border border-white/[0.08] bg-[#0C121D] p-6 sm:p-8 space-y-6">
              <div className="space-y-2">
                <h3 className="text-xl font-semibold text-white">APK Release Checklist Alerts</h3>
                <p className="text-sm leading-relaxed text-slate-400">
                  Validate your notification recipient or request release build checksums and the
                  full architecture reference.
                </p>
              </div>

              <form onSubmit={handleEmailSubmit} noValidate className="space-y-4">
                <div className="space-y-1.5">
                  <label htmlFor="release-email" className="block text-xs font-medium text-slate-300">
                    Notification Email Address
                  </label>
                  <input
                    id="release-email"
                    type="email"
                    value={emailInput}
                    onChange={(e) => {
                      setEmailInput(e.target.value);
                      if (formState.status !== 'idle') {
                        setFormState({ status: 'idle', message: '' });
                      }
                    }}
                    placeholder="you@example.com"
                    className="w-full rounded-lg border border-white/15 bg-[#070A10] px-3.5 py-2.5 text-sm text-white placeholder:text-slate-500 focus:border-[#15DFD2] focus:outline-none focus:ring-1 focus:ring-[#15DFD2]"
                  />
                </div>

                {formState.status === 'error' && (
                  <p role="alert" className="text-xs font-medium text-rose-400">
                    {formState.message}
                  </p>
                )}

                {formState.status === 'success' && (
                  <div
                    role="status"
                    className="flex items-start gap-2 rounded-lg border border-[#2CEE9D]/30 bg-[#2CEE9D]/10 p-3 text-xs text-[#2CEE9D]"
                  >
                    <CheckCircle2 className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
                    <span>{formState.message}</span>
                  </div>
                )}

                <button
                  type="submit"
                  className="w-full rounded-lg bg-[#09D1F9] px-4 py-2.5 text-sm font-semibold text-[#04101A] transition-colors hover:bg-[#22DCFF] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2]"
                >
                  Save Notification Email
                </button>
              </form>
            </div>
          </div>
        </section>
      </main>

      {/* Quiet Footer */}
      <footer className="border-t border-white/[0.07] py-10">
        <div className="mx-auto flex max-w-6xl flex-col gap-4 px-6 text-sm text-slate-400 sm:flex-row sm:items-center sm:justify-between">
          <div className="flex flex-wrap items-center gap-2">
            <span className="font-display font-semibold text-white">Nova</span>
            <span aria-hidden="true">·</span>
            <span>Native Android AI Personal Companion</span>
          </div>
          <div className="flex flex-wrap items-center gap-6">
            <a href="#playground" className="hover:text-white transition-colors">
              Playground
            </a>
            <a href="#architecture" className="hover:text-white transition-colors">
              Architecture
            </a>
            <a href="#guide" className="hover:text-white transition-colors">
              App Guide
            </a>
            <button
              type="button"
              onClick={triggerGuideDownload}
              className="hover:text-white transition-colors"
            >
              Download Spec
            </button>
          </div>
        </div>
      </footer>

      {/* Accessible Full App Guide Dialog */}
      {guideOpen && (
        <div
          role="dialog"
          aria-modal="true"
          aria-labelledby="full-guide-dialog-title"
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4 backdrop-blur-sm"
        >
          <div className="flex max-h-[88vh] w-full max-w-3xl flex-col overflow-hidden rounded-2xl border border-white/15 bg-[#0C121D]">
            <div className="flex items-center justify-between gap-4 border-b border-white/[0.08] px-6 py-4">
              <div>
                <h2 id="full-guide-dialog-title" className="text-lg font-semibold text-white">
                  Nova — Complete App Architecture &amp; Guide
                </h2>
                <p className="text-xs text-slate-400">
                  Mirrors NOVA_APP_COMPREHENSIVE_GUIDE.md in full start-to-finish order
                </p>
              </div>
              <div className="flex items-center gap-2 shrink-0">
                <button
                  type="button"
                  onClick={triggerGuideDownload}
                  className="inline-flex items-center gap-1.5 rounded-lg bg-[#09D1F9] px-3 py-1.5 text-xs font-semibold text-[#04101A] hover:bg-[#22DCFF]"
                >
                  <Download className="h-3.5 w-3.5" aria-hidden="true" />
                  Download .md
                </button>
                <button
                  type="button"
                  onClick={() => setGuideOpen(false)}
                  aria-label="Close full guide dialog"
                  className="rounded-lg border border-white/10 p-1.5 text-slate-300 hover:bg-white/10 hover:text-white"
                >
                  <X className="h-4 w-4" />
                </button>
              </div>
            </div>

            <div className="min-w-0 overflow-y-auto p-6 space-y-6">
              {APP_CHAPTERS.map((ch) => (
                <section
                  key={ch.id}
                  className="min-w-0 space-y-3 border-b border-white/[0.07] pb-6 last:border-none"
                >
                  <div className="flex flex-wrap items-center gap-2 text-xs text-[#15DFD2] font-mono">
                    <span>Chapter {ch.number}</span>
                    <span aria-hidden="true">·</span>
                    <span className="text-slate-400 break-words">{ch.modules.join(', ')}</span>
                  </div>
                  <h3 className="text-base font-semibold text-white">{ch.title}</h3>
                  <p className="text-sm leading-relaxed text-slate-300">{ch.summary}</p>
                  <p className="rounded-lg border border-white/[0.06] bg-[#070A10] p-3 text-xs leading-relaxed text-slate-300">
                    <span className="font-semibold text-[#15DFD2]">Under the hood: </span>
                    {ch.howItWorks}
                  </p>
                  <ul className="space-y-1 pt-0.5 text-xs text-slate-400">
                    {ch.highlights.map((h) => (
                      <li key={h}>• {h}</li>
                    ))}
                  </ul>

                  <div className="space-y-2 pt-1">
                    <details className="rounded-lg border border-white/[0.08] bg-[#070A10]">
                      <summary className="cursor-pointer select-none px-3.5 py-2 font-mono text-[11px] text-slate-200 hover:text-white">
                        Code Snippet · {ch.codeSnippet.filename}
                      </summary>
                      <pre className="max-h-64 overflow-x-auto border-t border-white/[0.07] p-3.5 font-mono text-[11px] leading-relaxed text-slate-200">
                        <code>{ch.codeSnippet.code}</code>
                      </pre>
                    </details>

                    {ch.promptSpec && (
                      <details className="rounded-lg border border-[#15DFD2]/25 bg-[#070A10]">
                        <summary className="cursor-pointer select-none px-3.5 py-2 font-mono text-[11px] text-[#15DFD2] hover:text-[#2CEE9D]">
                          Verbatim Prompt · {ch.promptSpec.title}
                        </summary>
                        <pre className="max-h-72 overflow-auto border-t border-white/[0.07] p-3.5 font-mono text-[11px] leading-relaxed text-slate-300 whitespace-pre-wrap break-words">
                          {ch.promptSpec.prompt}
                        </pre>
                      </details>
                    )}
                  </div>
                </section>
              ))}

              <section className="min-w-0 space-y-3 rounded-xl border border-white/[0.08] bg-[#070A10] p-4">
                <h3 className="text-sm font-semibold text-white">
                  Appendix · Synthesis Prompt &amp; Room DB v3 Tables
                </h3>
                <details className="rounded-lg border border-[#15DFD2]/25 bg-[#0C121D]">
                  <summary className="cursor-pointer select-none px-3.5 py-2 font-mono text-[11px] text-[#15DFD2] hover:text-[#2CEE9D]">
                    Verbatim Prompt · GroqClient.organizeInformation
                  </summary>
                  <pre className="max-h-64 overflow-auto border-t border-white/[0.07] p-3.5 font-mono text-[11px] leading-relaxed text-slate-300 whitespace-pre-wrap break-words">
                    {VERBATIM_PROMPTS.organizeSummaryPrompt}
                  </pre>
                </details>
                <p className="font-mono text-[11px] leading-relaxed text-slate-400">
                  Room v3 Tables: conversations · messages (FK) · task_history · skills ·
                  skill_execution_logs (FK) · contextual_memories
                </p>
              </section>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
