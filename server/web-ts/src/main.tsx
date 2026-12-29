import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import "./index.css";
import App from "./App";

// Cegah simpan/copy alamat gambar lewat klik kanan, long-press, dan drag
// khusus pada gambar/media saja. Klik kanan pada teks dan klik tombol/link
// unduh tidak disentuh. (Tidak bisa 100%: devtools/network tetap bisa.)
const MEDIA = "img, picture, video, canvas";
for (const type of ["contextmenu", "dragstart"] as const) {
  document.addEventListener(
    type,
    (e) => {
      if ((e.target as Element | null)?.closest?.(MEDIA)) e.preventDefault();
    },
    true
  );
}

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <App />
  </StrictMode>
);
