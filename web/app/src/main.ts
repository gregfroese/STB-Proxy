import { mount } from "svelte";
import "@fontsource-variable/inter";
import "./app.css";
import App from "./App.svelte";
import { isTvBrowser } from "./lib/device";
import { registerServiceWorker } from "./lib/pwa";

// TV browsers scroll the page, not boxes inside it; app.css adapts layouts under .tv.
const tv = isTvBrowser(navigator.userAgent);
document.documentElement.classList.toggle("tv", tv);
registerServiceWorker(tv);

const target = document.getElementById("app");
if (!target) throw new Error("Missing #app element");

const app = mount(App, { target });

export default app;
