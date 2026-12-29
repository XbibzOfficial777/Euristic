/* Logo E Euristic dari SVG user (splash_0_ykem) — bentuk polygon PERSIS,
   jangan diutak-atik. Animasi assemble-nya (stem jatuh, tiga bar geser
   masuk berurutan dengan overshoot) dibuat loop smooth: merakit, diam
   utuh, lepas halus, ulangi. prefers-reduced-motion: logo tampil utuh. */
export default function EuristicLogo({ className = "" }: { className?: string }) {
  return (
    <svg
      viewBox="0 0 120 120"
      role="img"
      aria-label="Euristic"
      onContextMenu={(e) => e.preventDefault()}
      onDragStart={(e) => e.preventDefault()}
      className={`euristic-logo select-none ${className}`}
      style={{ WebkitTouchCallout: "none" }}
    >
      <style>{`
        .e-piece { will-change: transform, opacity; }
        .e-stem { animation: e-stem 5s cubic-bezier(0.16, 1, 0.3, 1) infinite; }
        .e-bar-1 { opacity: 0; animation: e-bar 5s cubic-bezier(0.16, 1, 0.3, 1) 0.14s infinite; }
        .e-bar-2 { opacity: 0; animation: e-bar 5s cubic-bezier(0.16, 1, 0.3, 1) 0.23s infinite; }
        .e-bar-3 { opacity: 0; animation: e-bar 5s cubic-bezier(0.16, 1, 0.3, 1) 0.32s infinite; }
        @keyframes e-stem {
          0% { transform: translate(20px, -110px); opacity: 0; }
          7% { transform: translate(-1px, 4px); opacity: 1; }
          11%, 88% { transform: translate(0, 0); opacity: 1; }
          96%, 100% { transform: translate(20px, -110px); opacity: 0; }
        }
        @keyframes e-bar {
          0% { transform: translateX(-110px); opacity: 0; }
          7% { transform: translateX(4px); opacity: 1; }
          11%, 88% { transform: translateX(0); opacity: 1; }
          96%, 100% { transform: translateX(-110px); opacity: 0; }
        }
        @media (prefers-reduced-motion: reduce) {
          .e-piece { opacity: 1 !important; animation: none !important; }
        }
      `}</style>
      <g fill="currentColor">
        <polygon className="e-piece e-stem" points="31,22 46,22 28,98 13,98" />
        <polygon className="e-piece e-bar-1" points="54,22 103,22 98,40 49,40" />
        <polygon className="e-piece e-bar-2" points="47,51 92,51 87,69 42,69" />
        <polygon className="e-piece e-bar-3" points="40,80 91,80 86,98 35,98" />
      </g>
    </svg>
  );
}
