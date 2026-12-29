import { useId } from "react";

/* Logo Euristic animasi dari user (SVG murni + CSS, tanpa script/eksternal).
   prefers-reduced-motion: animasi mati, logo tampil utuh. */
export default function EuristicLogo({ className = "" }: { className?: string }) {
  const uid = useId().replace(/[^a-zA-Z0-9]/g, "");
  return (
    <svg
      viewBox="0 0 512 512"
      role="img"
      aria-label="Euristic"
      onContextMenu={(e) => e.preventDefault()}
      onDragStart={(e) => e.preventDefault()}
      className={`euristic-logo select-none ${className}`}
      style={{ WebkitTouchCallout: "none" }}
    >

                    <defs>
                        
                        <clipPath id={`${uid}-squircle-clip`}>
                            <rect x="24" y="24" width="464" height="464" rx="112" ry="112"/>
                        </clipPath>

                        
                        <radialGradient id={`${uid}-bg-grad`} cx="50%" cy="42%" r="72%">
                            <stop offset="0%" stopColor="#1d1812"/>
                            <stop offset="55%" stopColor="#0d0b08"/>
                            <stop offset="100%" stopColor="#050403"/>
                        </radialGradient>

                        
                        <radialGradient id={`${uid}-vinyl-glow-tl`} cx="18%" cy="18%" r="55%">
                            <stop offset="0%" stopColor="#f7e2be" stopOpacity="0.34"/>
                            <stop offset="30%" stopColor="#c9964c" stopOpacity="0.16"/>
                            <stop offset="68%" stopColor="#000000" stopOpacity="0"/>
                        </radialGradient>

                        
                        <radialGradient id={`${uid}-vinyl-glow-br`} cx="84%" cy="84%" r="52%">
                            <stop offset="0%" stopColor="#f0c578" stopOpacity="0.30"/>
                            <stop offset="32%" stopColor="#b58038" stopOpacity="0.14"/>
                            <stop offset="68%" stopColor="#000000" stopOpacity="0"/>
                        </radialGradient>

                        
                        <linearGradient id={`${uid}-vinyl-arc-gold`} x1="0%" y1="100%" x2="100%" y2="0%">
                            <stop offset="0%" stopColor="#f2c46d" stopOpacity="0"/>
                            <stop offset="45%" stopColor="#fff0cc" stopOpacity="0.95"/>
                            <stop offset="100%" stopColor="#d49b42" stopOpacity="0"/>
                        </linearGradient>

                        
                        <linearGradient id={`${uid}-ribbon-top`} x1="5%" y1="100%" x2="95%" y2="5%">
                            <stop offset="0%" stopColor="#edd5b1"/>
                            <stop offset="32%" stopColor="#fcf4e6"/>
                            <stop offset="100%" stopColor="#ffffff"/>
                        </linearGradient>

                        
                        <linearGradient id={`${uid}-ribbon-mid`} x1="0%" y1="75%" x2="100%" y2="10%">
                            <stop offset="0%" stopColor="#b57b28"/>
                            <stop offset="38%" stopColor="#f0bf62"/>
                            <stop offset="100%" stopColor="#fae0a5"/>
                        </linearGradient>

                        
                        <linearGradient id={`${uid}-ribbon-bot`} x1="0%" y1="100%" x2="100%" y2="0%">
                            <stop offset="0%" stopColor="#b87e2b"/>
                            <stop offset="48%" stopColor="#f2c368"/>
                            <stop offset="100%" stopColor="#fce3a6"/>
                        </linearGradient>

                        
                        <linearGradient id={`${uid}-note-head-grad`} x1="18%" y1="12%" x2="88%" y2="88%">
                            <stop offset="0%" stopColor="#fff6db"/>
                            <stop offset="42%" stopColor="#f2c368"/>
                            <stop offset="100%" stopColor="#b87e2b"/>
                        </linearGradient>

                        
                        <linearGradient id={`${uid}-note-stem-grad`} x1="0%" y1="100%" x2="0%" y2="0%">
                            <stop offset="0%" stopColor="#e5b357"/>
                            <stop offset="55%" stopColor="#f5c973"/>
                            <stop offset="100%" stopColor="#8f5f1e"/>
                        </linearGradient>

                        
                        <linearGradient id={`${uid}-floating-note-grad`} x1="0%" y1="0%" x2="100%" y2="100%">
                            <stop offset="0%" stopColor="#d4bc94" stopOpacity="0.88"/>
                            <stop offset="100%" stopColor="#7d6747" stopOpacity="0.5"/>
                        </linearGradient>

                        
                        <linearGradient id={`${uid}-shimmer-grad`} x1="0%" y1="0%" x2="100%" y2="0%">
                            <stop offset="0%" stopColor="#ffffff" stopOpacity="0"/>
                            <stop offset="44%" stopColor="#fff7de" stopOpacity="0"/>
                            <stop offset="50%" stopColor="#ffffff" stopOpacity="0.55"/>
                            <stop offset="56%" stopColor="#ffe08a" stopOpacity="0"/>
                            <stop offset="100%" stopColor="#ffffff" stopOpacity="0"/>
                        </linearGradient>

                        
                        <clipPath id={`${uid}-emblem-clip`}>
                            <ellipse cx="164" cy="364" rx="48" ry="34" transform="rotate(-30 164 364)"/>
                            <path d="M 194 356 L 216 250 L 236 244 L 212 362 Z"/>
                            <path d="M 222 350 C 228 300, 250 280, 326 280 C 312 318, 286 350, 222 350 Z"/>
                            <path d="M 178 296 C 186 226, 226 210, 354 198 C 334 242, 294 260, 234 260 C 210 260, 192 274, 178 296 Z"/>
                            <path d="M 164 294 C 158 192, 200 136, 304 136 L 392 136 C 378 176, 340 192, 284 192 C 224 192, 186 218, 164 294 Z"/>
                        </clipPath>

                        
                        <filter id={`${uid}-gold-glow`} x="-30%" y="-30%" width="160%" height="160%">
                            <feGaussianBlur stdDeviation="3.5" result="blur"/>
                            <feMerge>
                                <feMergeNode in="blur"/>
                                <feMergeNode in="SourceGraphic"/>
                            </feMerge>
                        </filter>

                        <filter id={`${uid}-emblem-shadow`} x="-20%" y="-20%" width="140%" height="140%">
                            <feDropShadow dx="0" dy="10" stdDeviation="12" floodColor="#000000" floodOpacity="0.7"/>
                        </filter>

                        <style>{`
                            /* LOOP TERUS: siklus 9 detik — puzzle merakit (stagger),
                               logo utuh diam ~6 detik, lalu lepas halus balik ke
                               pose awal (0% = 100%) supaya loop mulus tanpa lompat. */
                            .puzzle-piece {
                                opacity: 0;
                                transform-box: fill-box;
                                transform-origin: center;
                                will-change: transform, opacity;
                            }

                            .piece-note-head {
                                animation: p-head 9s cubic-bezier(0.16, 1, 0.3, 1) infinite;
                            }
                            @keyframes p-head {
                                0% { opacity: 0; transform: translate(-28px, 24px) scale(0.9); }
                                12%, 88% { opacity: 1; transform: translate(0, 0) scale(1); }
                                100% { opacity: 0; transform: translate(-28px, 24px) scale(0.9); }
                            }

                            .piece-stem {
                                animation: p-stem 9s cubic-bezier(0.16, 1, 0.3, 1) infinite;
                            }
                            @keyframes p-stem {
                                0%, 2% { opacity: 0; transform: translate(-6px, 30px) scaleY(0.75); }
                                14%, 86% { opacity: 1; transform: translate(0, 0) scaleY(1); }
                                98%, 100% { opacity: 0; transform: translate(-6px, 30px) scaleY(0.75); }
                            }

                            .piece-ribbon-bot {
                                animation: p-bot 9s cubic-bezier(0.16, 1, 0.3, 1) infinite;
                            }
                            @keyframes p-bot {
                                0%, 4% { opacity: 0; transform: translate(36px, 10px) scale(0.94); }
                                16%, 84% { opacity: 1; transform: translate(0, 0) scale(1); }
                                96%, 100% { opacity: 0; transform: translate(36px, 10px) scale(0.94); }
                            }

                            .piece-ribbon-mid {
                                animation: p-mid 9s cubic-bezier(0.16, 1, 0.3, 1) infinite;
                            }
                            @keyframes p-mid {
                                0%, 6% { opacity: 0; transform: translate(-34px, -10px) scale(0.95); }
                                18%, 82% { opacity: 1; transform: translate(0, 0) scale(1); }
                                94%, 100% { opacity: 0; transform: translate(-34px, -10px) scale(0.95); }
                            }

                            .piece-ribbon-top {
                                animation: p-top 9s cubic-bezier(0.16, 1, 0.3, 1) infinite;
                            }
                            @keyframes p-top {
                                0%, 8% { opacity: 0; transform: translate(32px, -28px) scale(0.95); }
                                20%, 80% { opacity: 1; transform: translate(0, 0) scale(1); }
                                92%, 100% { opacity: 0; transform: translate(32px, -28px) scale(0.95); }
                            }

                            /* Tapered Swoosh Reveal (ikut siklus 9 detik) */
                            .swoosh-reveal {
                                opacity: 0;
                                animation: swoosh-in 9s cubic-bezier(0.16, 1, 0.3, 1) infinite;
                            }
                            @keyframes swoosh-in {
                                0%, 10% { opacity: 0; transform: scale(0.96); }
                                24%, 82% { opacity: 1; transform: scale(1); }
                                96%, 100% { opacity: 0; transform: scale(0.96); }
                            }

                            .intro-fade {
                                opacity: 0;
                                animation: fade-soft 9s cubic-bezier(0.16, 1, 0.3, 1) infinite;
                            }
                            @keyframes fade-soft {
                                0%, 12% { opacity: 0; transform: translateY(6px); }
                                24%, 84% { opacity: 1; transform: translateY(0); }
                                96%, 100% { opacity: 0; transform: translateY(6px); }
                            }

                            /* AMBIENT MOTION — infinite, delay negatif = fase awal
                               (tanpa jeda diam / pose salah di detik pertama) */
                            .emblem-float {
                                transform-origin: 256px 256px;
                                animation: float-gentle 6.5s ease-in-out infinite;
                            }
                            @keyframes float-gentle {
                                0%, 100% { transform: translateY(0px); }
                                50% { transform: translateY(-5px); }
                            }

                            .shimmer-sweep {
                                animation: sweep 5.5s cubic-bezier(0.25, 0.1, 0.25, 1) -2s infinite;
                            }
                            @keyframes sweep {
                                0% { transform: translateX(-340px) skewX(-24deg); }
                                50%, 100% { transform: translateX(520px) skewX(-24deg); }
                            }

                            .vinyl-pulse {
                                animation: sheen-breathe 5.5s ease-in-out infinite alternate;
                            }
                            @keyframes sheen-breathe {
                                0% { opacity: 0.72; }
                                100% { opacity: 1; }
                            }

                            .note-float-1 {
                                animation: bob-1 5.2s ease-in-out -1.3s infinite;
                            }
                            .note-float-2 {
                                animation: bob-2 5.8s ease-in-out -2.9s infinite;
                            }
                            @keyframes bob-1 {
                                0%, 100% { transform: translate(394px, 98px) rotate(0deg); }
                                50% { transform: translate(396px, 88px) rotate(4deg); }
                            }
                            @keyframes bob-2 {
                                0%, 100% { transform: translate(84px, 256px) scale(0.84) rotate(0deg); }
                                50% { transform: translate(82px, 246px) scale(0.86) rotate(-4deg); }
                            }

                            @media (prefers-reduced-motion: reduce) {
                                .puzzle-piece, .swoosh-reveal, .intro-fade { opacity: 1 !important; animation: none !important; }
                                .emblem-float, .shimmer-sweep, .vinyl-pulse, .note-float-1, .note-float-2 { animation: none !important; }
                                .note-float-1 { transform: translate(394px, 98px); }
                                .note-float-2 { transform: translate(84px, 256px) scale(0.84); }
                            }
`}</style>
                    </defs>

                    <g clipPath={`url(#${uid}-squircle-clip)`}>
                        
                        <rect x="24" y="24" width="464" height="464" fill={`url(#${uid}-bg-grad)`}/>

                        
                        <rect x="24" y="24" width="464" height="464" fill={`url(#${uid}-vinyl-glow-tl)`} className="vinyl-pulse"/>
                        <rect x="24" y="24" width="464" height="464" fill={`url(#${uid}-vinyl-glow-br)`} className="vinyl-pulse"/>

                        
                        <g fill="none" stroke="#f5deb3" strokeLinecap="round">
                            <circle cx="20" cy="20" r="120" strokeWidth="0.7" opacity="0.14"/>
                            <circle cx="20" cy="20" r="134" strokeWidth="0.7" opacity="0.18"/>
                            <circle cx="20" cy="20" r="148" strokeWidth="0.8" opacity="0.22"/>
                            <circle cx="20" cy="20" r="162" strokeWidth="0.7" opacity="0.16"/>
                            <circle cx="20" cy="20" r="176" strokeWidth="0.8" opacity="0.24"/>
                            <circle cx="20" cy="20" r="192" strokeWidth="0.7" opacity="0.14"/>
                            <circle cx="20" cy="20" r="212" strokeWidth="1.4" stroke={`url(#${uid}-vinyl-arc-gold)`} opacity="0.95" filter={`url(#${uid}-gold-glow)`}/>
                            <circle cx="20" cy="20" r="244" strokeWidth="0.7" opacity="0.12"/>
                        </g>

                        
                        <g fill="none" stroke="#f0c97e" strokeLinecap="round">
                            <circle cx="492" cy="492" r="122" strokeWidth="0.7" opacity="0.14"/>
                            <circle cx="492" cy="492" r="138" strokeWidth="0.8" opacity="0.20"/>
                            <circle cx="492" cy="492" r="154" strokeWidth="0.7" opacity="0.16"/>
                            <circle cx="492" cy="492" r="170" strokeWidth="0.8" opacity="0.22"/>
                            <circle cx="492" cy="492" r="188" strokeWidth="1.3" stroke={`url(#${uid}-vinyl-arc-gold)`} opacity="0.9" filter={`url(#${uid}-gold-glow)`}/>
                            <circle cx="492" cy="492" r="214" strokeWidth="0.7" opacity="0.12"/>
                        </g>

                        
                        <g className="swoosh-reveal" filter={`url(#${uid}-gold-glow)`}>
                            
                            <path d="M 88 294 C 36 364, 114 422, 232 404 C 118 416, 48 358, 88 294 Z" fill={`url(#${uid}-ribbon-mid)`} opacity="0.92"/>
                            
                            <path d="M 384 166 C 476 174, 482 246, 360 318 C 468 242, 464 180, 384 166 Z" fill={`url(#${uid}-ribbon-mid)`} opacity="0.9"/>
                        </g>

                        
                        <g className="note-float-1">
                            <path d="M 10 29 L 10 6 L 32 1 L 32 23" fill="none" stroke={`url(#${uid}-floating-note-grad)`} strokeWidth="4.2" strokeLinecap="round" strokeLinejoin="round"/>
                            <ellipse cx="5" cy="30" rx="6.2" ry="4.6" transform="rotate(-18 5 30)" fill={`url(#${uid}-floating-note-grad)`}/>
                            <ellipse cx="27" cy="24" rx="6.2" ry="4.6" transform="rotate(-18 27 24)" fill={`url(#${uid}-floating-note-grad)`}/>
                        </g>
                        <g className="note-float-2">
                            <path d="M 10 29 L 10 6 L 30 2 L 30 23" fill="none" stroke={`url(#${uid}-floating-note-grad)`} strokeWidth="4.2" strokeLinecap="round" strokeLinejoin="round"/>
                            <ellipse cx="5" cy="30" rx="6.2" ry="4.6" transform="rotate(-18 5 30)" fill={`url(#${uid}-floating-note-grad)`}/>
                            <ellipse cx="25" cy="24" rx="6.2" ry="4.6" transform="rotate(-18 25 24)" fill={`url(#${uid}-floating-note-grad)`}/>
                        </g>

                        
                        <g className="emblem-float" filter={`url(#${uid}-emblem-shadow)`}>
                            
                            <path className="puzzle-piece piece-stem" d="M 194 356 L 216 250 L 236 244 L 212 362 Z" fill={`url(#${uid}-note-stem-grad)`}/>

                            
                            <ellipse className="puzzle-piece piece-note-head" cx="164" cy="364" rx="48" ry="34" transform="rotate(-30 164 364)" fill={`url(#${uid}-note-head-grad)`}/>

                            
                            <path className="puzzle-piece piece-ribbon-bot" d="M 222 350 C 228 300, 250 280, 326 280 C 312 318, 286 350, 222 350 Z" fill={`url(#${uid}-ribbon-bot)`}/>

                            
                            <path className="puzzle-piece piece-ribbon-mid" d="M 178 296 C 186 226, 226 210, 354 198 C 334 242, 294 260, 234 260 C 210 260, 192 274, 178 296 Z" fill={`url(#${uid}-ribbon-mid)`}/>

                            
                            <path className="puzzle-piece piece-ribbon-top" d="M 164 294 C 158 192, 200 136, 304 136 L 392 136 C 378 176, 340 192, 284 192 C 224 192, 186 218, 164 294 Z" fill={`url(#${uid}-ribbon-top)`}/>

                            
                            <g clipPath={`url(#${uid}-emblem-clip)`} pointerEvents="none">
                                <rect x="0" y="90" width="220" height="340" fill={`url(#${uid}-shimmer-grad)`} className="shimmer-sweep"/>
                            </g>
                        </g>

                        
                        <rect x="24" y="24" width="464" height="464" rx="112" ry="112" fill="none" stroke="rgba(255,235,195,0.12)" strokeWidth="1.5"/>
                    </g>
                
    </svg>
  );
}
