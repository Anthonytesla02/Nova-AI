import { useState } from 'react';
import { motion, AnimatePresence } from 'motion/react';
import { BookOpen, Download, Sparkles } from 'lucide-react';
import {
  APP_CHAPTERS,
  buildFullGuideMarkdown,
  MEMORY_LAYERS,
  MemoryLayerInfo,
} from '../data/novaContent';

interface ArchitectureAndGuideProps {
  onOpenFullGuideModal: () => void;
}

export function triggerGuideDownload() {
  const markdown = buildFullGuideMarkdown();
  const blob = new Blob([markdown], { type: 'text/markdown;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = 'Nova-Complete-App-Guide.md';
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
  URL.revokeObjectURL(url);
}

export function ArchitectureAndGuide({ onOpenFullGuideModal }: ArchitectureAndGuideProps) {
  const [selectedMemId, setSelectedMemId] = useState<string>(MEMORY_LAYERS[0].id);
  const [selectedChapterId, setSelectedChapterId] = useState<string>(APP_CHAPTERS[0].id);
  const [deviceImgFailed, setDeviceImgFailed] = useState(false);
  const [archImgFailed, setArchImgFailed] = useState(false);

  const activeMemory: MemoryLayerInfo =
    MEMORY_LAYERS.find((m) => m.id === selectedMemId) ?? MEMORY_LAYERS[0];
  const activeChapter =
    APP_CHAPTERS.find((c) => c.id === selectedChapterId) ?? APP_CHAPTERS[0];

  return (
    <>
      {/* Section: Asymmetric Capabilities & Studio Hardware Showcase */}
      <section id="architecture" className="border-t border-white/[0.06] py-20 lg:py-28">
        <div className="mx-auto max-w-6xl px-6 space-y-16">
          <div className="max-w-2xl space-y-3">
            <p className="text-sm font-medium text-[#15DFD2]">
              Architecture &amp; Capabilities
            </p>
            <h2 className="text-3xl font-semibold tracking-tight text-white sm:text-4xl [text-wrap:balance]">
              Built specifically for Android&apos;s live surface and accessibility layer
            </h2>
            <p className="text-base leading-relaxed text-slate-400">
              Every visual element, gesture, and automation path runs natively in Kotlin and Jetpack
              Compose with encrypted on-device storage.
            </p>
          </div>

          {/* Asymmetric Bento Showcase */}
          <div className="grid grid-cols-1 gap-6 lg:grid-cols-3 items-stretch">
            {/* Large Col-Span-2 Hardware Card */}
            <article className="lg:col-span-2 flex flex-col justify-between overflow-hidden rounded-2xl border border-white/[0.08] bg-[#0C121D]">
              <div className="relative h-64 sm:h-80 w-full overflow-hidden bg-[#070A10]">
                {!deviceImgFailed ? (
                  <img
                    src="/src/assets/images/nova_device_showcase_1796829169702.jpg"
                    alt="Flagship Android hardware on dark obsidian plinth illuminated with cyan-mint rim lighting"
                    referrerPolicy="no-referrer"
                    onError={() => setDeviceImgFailed(true)}
                    className="h-full w-full object-cover object-center transition-transform duration-700 hover:scale-[1.03]"
                  />
                ) : (
                  <div className="flex h-full w-full items-center justify-center bg-gradient-to-br from-[#0B1F2E] via-[#070A10] to-[#0A2520]">
                    <span className="font-mono text-sm text-[#15DFD2]">Nova Android Hardware Runtime</span>
                  </div>
                )}
                <div
                  aria-hidden="true"
                  className="pointer-events-none absolute inset-0 bg-gradient-to-t from-[#0C121D] via-[#0C121D]/25 to-transparent"
                />
              </div>

              <div className="p-6 sm:p-8 space-y-3">
                <div className="flex flex-wrap items-center gap-2 text-xs text-slate-400">
                  <span>01. System-Wide Overlay &amp; Splash</span>
                  <span aria-hidden="true">·</span>
                  <span className="font-mono text-slate-300">NovaOverlayService + NovaSplashScreen</span>
                </div>
                <h3 className="text-xl font-semibold text-white sm:text-2xl">
                  Expressive character across launcher icon, splash, and floating bubble
                </h3>
                <p className="text-sm sm:text-base leading-relaxed text-slate-400">
                  Starts with an animated splash sequence where Nova peers around, leaps with
                  squash-and-stretch physics, and flashes happy chevron eyes. Outside the app,
                  VelocityTracker fling physics keep the floating companion silky-smooth across any screen.
                </p>
              </div>
            </article>

            {/* Right Col-Span-1 Neural Memory Chamber Visual Card */}
            <article className="flex flex-col justify-between overflow-hidden rounded-2xl border border-white/[0.08] bg-[#0C121D]">
              <div className="relative h-56 sm:h-64 lg:h-56 w-full overflow-hidden bg-[#070A10]">
                {!archImgFailed ? (
                  <img
                    src="/src/assets/images/nova_neural_architecture_1796829167923.jpg"
                    alt="Six isometric obsidian memory chambers connected by glowing cyan optical conduits"
                    referrerPolicy="no-referrer"
                    onError={() => setArchImgFailed(true)}
                    className="h-full w-full object-cover object-center transition-transform duration-700 hover:scale-[1.03]"
                  />
                ) : (
                  <div className="flex h-full w-full items-center justify-center bg-gradient-to-br from-[#091A26] to-[#070A10]">
                    <Sparkles className="h-8 w-8 text-[#15DFD2]" />
                  </div>
                )}
                <div
                  aria-hidden="true"
                  className="pointer-events-none absolute inset-0 bg-gradient-to-t from-[#0C121D] via-transparent to-transparent"
                />
              </div>

              <div className="p-6 sm:p-7 space-y-3">
                <div className="flex items-center gap-2 text-xs text-slate-400">
                  <span>02. Persistent Brain</span>
                  <span aria-hidden="true">·</span>
                  <span className="font-mono text-slate-300">Room DB v4</span>
                </div>
                <h3 className="text-xl font-semibold text-white">
                  Six structured memory chambers
                </h3>
                <p className="text-sm leading-relaxed text-slate-400">
                  Separates user preferences, personal facts, frequent app counts, past tasks, saved
                  workflows, and ongoing threads—fully inspectable and editable at any time.
                </p>
              </div>
            </article>
          </div>

          {/* Interactive 6-Category Memory Inspector */}
          <div className="rounded-2xl border border-white/[0.08] bg-[#0C121D] p-6 sm:p-8">
            <div className="mb-6 flex flex-col gap-2 sm:flex-row sm:items-end sm:justify-between">
              <div>
                <h3 className="text-xl font-semibold text-white">
                  Explore Nova&apos;s 6 Contextual Memory Categories
                </h3>
                <p className="text-sm text-slate-400">
                  Inspect how <span className="font-mono text-slate-300">MemoryScreen.kt</span> and{' '}
                  <span className="font-mono text-slate-300">MemoryContextBuilder.kt</span> organize memory.
                </p>
              </div>
              <span className="font-mono text-xs text-[#15DFD2] tabular-nums">
                Schema Table: contextual_memories
              </span>
            </div>

            <div className="mb-6 flex flex-wrap gap-1.5 rounded-xl border border-white/[0.07] bg-[#070A10] p-1.5">
              {MEMORY_LAYERS.map((layer) => {
                const selected = layer.id === selectedMemId;
                return (
                  <button
                    key={layer.id}
                    type="button"
                    onClick={() => setSelectedMemId(layer.id)}
                    className={`rounded-lg px-3.5 py-2 text-xs sm:text-sm font-medium transition-colors whitespace-nowrap shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] ${
                      selected
                        ? 'bg-[#15DFD2]/15 text-[#2CEE9D]'
                        : 'text-slate-400 hover:text-slate-100'
                    }`}
                  >
                    {layer.shortLabel}
                  </button>
                );
              })}
            </div>

            <AnimatePresence mode="wait">
              <motion.div
                key={activeMemory.id}
                initial={{ opacity: 0, y: 6 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -4 }}
                transition={{ duration: 0.16 }}
                className="grid grid-cols-1 gap-6 lg:grid-cols-12"
              >
                <div className="lg:col-span-5 space-y-2">
                  <div className="flex items-center gap-2 text-xs text-slate-400">
                    <span className="font-mono text-[#09D1F9]">{activeMemory.enumKey}</span>
                    <span aria-hidden="true">·</span>
                    <span>{activeMemory.origin}</span>
                  </div>
                  <h4 className="text-lg font-semibold text-white">{activeMemory.title}</h4>
                  <p className="text-sm leading-relaxed text-slate-400">{activeMemory.description}</p>
                </div>

                <div className="lg:col-span-7 grid grid-cols-1 gap-3 sm:grid-cols-2">
                  {activeMemory.sampleEntries.map((entry) => (
                    <div
                      key={entry.title}
                      className="rounded-xl border border-white/[0.07] bg-[#070A10] p-4 space-y-2"
                    >
                      <div className="flex items-center justify-between gap-2 text-xs text-slate-400 tabular-nums">
                        <span>Importance {entry.importance}/5</span>
                        <span aria-hidden="true">·</span>
                        <span>Used {entry.usageCount}x</span>
                      </div>
                      <p className="text-sm font-semibold text-white">{entry.title}</p>
                      <p className="text-xs leading-relaxed text-slate-400">{entry.detail}</p>
                    </div>
                  ))}
                </div>
              </motion.div>
            </AnimatePresence>
          </div>
        </div>
      </section>

      {/* Section: Complete Start-to-Finish App Guide Explorer */}
      <section id="guide" className="border-t border-white/[0.06] py-20 lg:py-28">
        <div className="mx-auto max-w-6xl px-6">
          <div className="mb-10 flex flex-col gap-6 lg:flex-row lg:items-end lg:justify-between">
            <div className="max-w-2xl space-y-3">
              <p className="text-sm font-medium text-[#15DFD2]">
                Start-to-Finish System Documentation
              </p>
              <h2 className="text-3xl font-semibold tracking-tight text-white sm:text-4xl [text-wrap:balance]">
                Every module, screen, and workflow explained end to end
              </h2>
              <p className="text-base leading-relaxed text-slate-400">
                Browse the eight chapters covering cold-start animation through Wake Word, Live Voice,
                Weather &amp; Notes, or inspect the full specification in <span className="font-mono text-slate-300">NOVA_APP_COMPREHENSIVE_GUIDE.md</span>.
              </p>
            </div>

            <div className="flex flex-wrap items-center gap-3 shrink-0">
              <button
                type="button"
                onClick={onOpenFullGuideModal}
                className="inline-flex items-center gap-2 rounded-lg bg-[#09D1F9] px-4 py-2.5 text-sm font-semibold text-[#04101A] transition-colors hover:bg-[#22DCFF] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] whitespace-nowrap shrink-0"
              >
                <BookOpen className="h-4 w-4" aria-hidden="true" />
                Open Full Guide
              </button>
              <button
                type="button"
                onClick={triggerGuideDownload}
                className="inline-flex items-center gap-2 rounded-lg border border-white/10 bg-white/[0.03] px-4 py-2.5 text-sm font-medium text-slate-200 transition-colors hover:bg-white/[0.08] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] whitespace-nowrap shrink-0"
              >
                <Download className="h-4 w-4" aria-hidden="true" />
                Download Markdown
              </button>
            </div>
          </div>

          <div className="grid grid-cols-1 gap-6 lg:grid-cols-12 items-stretch">
            {/* Chapter Selector Column */}
            <div className="lg:col-span-5 space-y-2">
              {APP_CHAPTERS.map((ch) => {
                const active = ch.id === selectedChapterId;
                return (
                  <button
                    key={ch.id}
                    type="button"
                    onClick={() => setSelectedChapterId(ch.id)}
                    className={`w-full text-left rounded-xl border p-4 transition-all duration-150 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2] ${
                      active
                        ? 'border-[#15DFD2]/50 bg-[#15DFD2]/[0.07]'
                        : 'border-white/[0.07] bg-[#0C121D] hover:border-white/20'
                    }`}
                  >
                    <div className="flex items-baseline gap-3">
                      <span className="font-mono text-xs text-[#15DFD2] tabular-nums">
                        {ch.number}.
                      </span>
                      <div>
                        <p className="text-sm font-semibold text-white">{ch.title}</p>
                        <p className="mt-0.5 text-xs text-slate-400">{ch.subtitle}</p>
                      </div>
                    </div>
                  </button>
                );
              })}
            </div>

            {/* Active Chapter Deep-Dive */}
            <div className="lg:col-span-7 min-w-0 flex flex-col justify-between rounded-2xl border border-white/[0.08] bg-[#0C121D] p-6 sm:p-8">
              <AnimatePresence mode="wait">
                <motion.div
                  key={activeChapter.id}
                  initial={{ opacity: 0, y: 8 }}
                  animate={{ opacity: 1, y: 0 }}
                  exit={{ opacity: 0, y: -6 }}
                  transition={{ duration: 0.16 }}
                  className="min-w-0 space-y-5"
                >
                  <div className="space-y-2 border-b border-white/[0.07] pb-5">
                    <div className="flex items-center gap-2 text-xs text-slate-400">
                      <span className="font-mono text-[#15DFD2]">Chapter {activeChapter.number}</span>
                      <span aria-hidden="true">·</span>
                      <span>{activeChapter.subtitle}</span>
                    </div>
                    <h3 className="text-2xl font-semibold text-white">{activeChapter.title}</h3>
                    <p className="text-sm sm:text-base leading-relaxed text-slate-300">
                      {activeChapter.summary}
                    </p>
                  </div>

                  <div className="rounded-xl border border-white/[0.07] bg-[#070A10]/80 p-4 space-y-1.5">
                    <h4 className="text-xs font-semibold tracking-wide text-[#15DFD2]">
                      How It Works Internally
                    </h4>
                    <p className="text-xs sm:text-sm leading-relaxed text-slate-300">
                      {activeChapter.howItWorks}
                    </p>
                  </div>

                  <div className="space-y-2.5">
                    <h4 className="text-xs font-semibold tracking-wide text-slate-400">
                      Key Functional Highlights
                    </h4>
                    <ul className="space-y-2 text-sm text-slate-300">
                      {activeChapter.highlights.map((item) => (
                        <li key={item} className="flex items-start gap-2.5">
                          <span
                            aria-hidden="true"
                            className="mt-2 h-1.5 w-1.5 shrink-0 rounded-full bg-[#2CEE9D]"
                          />
                          <span>{item}</span>
                        </li>
                      ))}
                    </ul>
                  </div>

                  {/* Real Implementation Snippet */}
                  <div className="min-w-0 overflow-hidden rounded-xl border border-white/[0.08] bg-[#070A10]">
                    <div className="flex items-center justify-between gap-3 border-b border-white/[0.07] px-3.5 py-2">
                      <span className="truncate font-mono text-[11px] text-slate-300">
                        {activeChapter.codeSnippet.filename}
                      </span>
                      <span className="shrink-0 font-mono text-[11px] uppercase text-[#2CEE9D]">
                        {activeChapter.codeSnippet.language}
                      </span>
                    </div>
                    <pre className="max-h-60 overflow-x-auto p-3.5 font-mono text-[11.5px] leading-relaxed text-slate-200">
                      <code>{activeChapter.codeSnippet.code}</code>
                    </pre>
                  </div>

                  {/* Optional Verbatim AI Prompt Specification */}
                  {activeChapter.promptSpec && (
                    <details className="group rounded-xl border border-[#15DFD2]/25 bg-[#070A10]">
                      <summary className="flex cursor-pointer list-none items-center justify-between gap-3 px-4 py-3 text-xs font-semibold text-[#15DFD2] transition-colors hover:text-[#2CEE9D] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#15DFD2]">
                        <span>Verbatim Prompt · {activeChapter.promptSpec.title}</span>
                        <span className="font-mono text-[11px] text-slate-400 group-open:hidden">
                          Expand
                        </span>
                        <span className="hidden font-mono text-[11px] text-slate-400 group-open:inline">
                          Collapse
                        </span>
                      </summary>
                      <pre className="max-h-72 overflow-auto border-t border-white/[0.07] p-4 font-mono text-[11px] leading-relaxed text-slate-300 whitespace-pre-wrap break-words">
                        {activeChapter.promptSpec.prompt}
                      </pre>
                    </details>
                  )}

                  <div className="space-y-1.5 pt-2 border-t border-white/[0.07]">
                    <p className="text-xs text-slate-400">Implemented Kotlin &amp; XML Modules</p>
                    <p className="font-mono text-xs leading-relaxed text-slate-300 break-words">
                      {activeChapter.modules.join(' · ')}
                    </p>
                  </div>
                </motion.div>
              </AnimatePresence>
            </div>
          </div>
        </div>
      </section>
    </>
  );
}
