export default function App() {
  return (
    <main className="min-h-screen bg-[#070A10] text-slate-100 px-6 py-12 font-sans">
      <div className="max-w-3xl mx-auto space-y-6">
        <header className="space-y-2 border-b border-slate-800 pb-6">
          <p className="text-xs uppercase tracking-widest text-sky-400">
            Native Android Kotlin &amp; Jetpack Compose Project
          </p>
          <h1 className="text-2xl font-semibold text-white">
            Nova — AI-Powered Android Personal Assistant (Phases 1 &amp; 2)
          </h1>
          <p className="text-sm text-slate-400">
            This repository contains the native Android source code powered by Groq AI and configured for Codemagic.io APK builds.
          </p>
        </header>

        <section className="space-y-3 bg-[#0E1420] border border-slate-800 rounded-xl p-5">
          <h2 className="text-base font-medium text-white">Build Installable APK on Codemagic.io</h2>
          <ol className="list-decimal list-inside space-y-1.5 text-sm text-slate-300">
            <li>Push this repository to GitHub, GitLab, or Bitbucket.</li>
            <li>Connect the repository in Codemagic.io using <code className="text-sky-300">codemagic.yaml</code>.</li>
            <li>Run the <code className="text-sky-300">nova-android-debug</code> workflow to execute unit tests and build <code className="text-sky-300">app-debug.apk</code>.</li>
            <li>Add your Groq API key inside Nova&apos;s Setup screen on your Android phone (encrypted via EncryptedSharedPreferences).</li>
          </ol>
        </section>

        <section className="space-y-3 bg-[#0E1420] border border-slate-800 rounded-xl p-5">
          <h2 className="text-base font-medium text-white">Implemented Android Modules (Phases 1 &amp; 2)</h2>
          <ul className="space-y-1.5 text-sm text-slate-300 font-mono">
            <li>app/src/main/java/com/nova/assistant/MainActivity.kt</li>
            <li>app/src/main/java/com/nova/assistant/NovaCoordinator.kt</li>
            <li>app/src/main/java/com/nova/assistant/ai/GroqClient.kt</li>
            <li>app/src/main/java/com/nova/assistant/overlay/NovaOverlayService.kt</li>
            <li>app/src/main/java/com/nova/assistant/ui/components/NovaAvatarCanvas.kt</li>
            <li>app/src/main/java/com/nova/assistant/accessibility/NovaAccessibilityService.kt</li>
            <li>app/src/main/java/com/nova/assistant/accessibility/DemonstrationRecorder.kt</li>
            <li>app/src/main/java/com/nova/assistant/accessibility/WorkflowEngine.kt</li>
            <li>app/src/main/java/com/nova/assistant/domain/SkillMatcher.kt &amp; WorkflowSerializer.kt</li>
            <li>app/src/main/java/com/nova/assistant/ui/screens/SkillsScreen.kt</li>
            <li>app/src/main/java/com/nova/assistant/data/local/NovaDatabase.kt (v2)</li>
          </ul>
        </section>
      </div>
    </main>
  );
}
