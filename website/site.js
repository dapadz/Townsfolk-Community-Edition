// Content and download links remain available without JavaScript.
const menu = document.getElementById("menu");
const nav = document.getElementById("navigation");

function toggleMenu(open) {
    menu.setAttribute("aria-expanded", String(open));
    nav.classList.toggle("open", open);
}

document.documentElement.classList.add("js");
menu.addEventListener("click", () => toggleMenu(!nav.classList.contains("open")));
document.addEventListener("click", event => {
    if (!menu.contains(event.target)) toggleMenu(false);
});
document.addEventListener("keydown", event => {
    if (event.key === "Escape" && nav.classList.contains("open")) {
        toggleMenu(false);
        menu.focus();
    }
});

const language = document.querySelector(".languages a");
language.addEventListener("click", () => {
    language.hash = location.hash;
});

function enableGallery() {
    const scene = document.getElementById("scene");
    const scenes = JSON.parse(document.getElementById("scenes").textContent);
    const caption = document.getElementById("caption");
    const counter = document.getElementById("counter");
    const pad = n => String(n).padStart(2, "0");
    let index = 0;
    function move(step) {
        index = (index + step + scenes.length) % scenes.length;
        const [url, label] = scenes[index];
        scene.src = url;
        scene.alt = label;
        caption.textContent = label;
        counter.textContent = pad(index + 1) + " / " + pad(scenes.length);
    }
    const controls = document.querySelector(".gallery-controls");
    controls.hidden = false;
    document.getElementById("next").addEventListener("click", () => move(1));
    document.getElementById("previous").addEventListener("click", () => move(-1));
    controls.addEventListener("keydown", event => {
        if (event.key === "ArrowLeft") move(-1);
        if (event.key === "ArrowRight") move(1);
    });

    const dialog = document.getElementById("photo");
    function showPhoto(image) {
        const photo = dialog.querySelector("img");
        photo.src = image.src;
        photo.alt = image.alt;
        dialog.querySelector("p").textContent = image.alt;
        dialog.showModal();
    }
    document.getElementById("enlarge").addEventListener("click", () => showPhoto(scene));
    for (const button of document.querySelectorAll("[data-photo]")) {
        button.addEventListener("click", () => showPhoto(button.querySelector("img")));
    }
    dialog.querySelector("button").addEventListener("click", () => dialog.close());
    dialog.addEventListener("click", event => {
        if (event.target === dialog) dialog.close();
    });

    const choices = document.querySelector(".choices");
    choices.hidden = false;
    function select(id) {
        for (const button of choices.children) {
            const panel = document.getElementById(button.getAttribute("aria-controls"));
            const selected = panel.id === id;
            button.setAttribute("aria-pressed", String(selected));
            panel.hidden = !selected;
        }
    }
    for (const button of choices.children) {
        button.addEventListener("click", () => select(button.getAttribute("aria-controls")));
    }
    const current = document.getElementById(location.hash.slice(1));
    select(current?.matches(".pair") ? current.id : choices.firstElementChild.getAttribute("aria-controls"));
}

function enableFilters() {
    const toolbar = document.querySelector(".filters");
    const query = toolbar.querySelector("input");
    const category = toolbar.querySelector("select");
    const count = toolbar.querySelector("output");
    const empty = document.querySelector(".empty");
    const normalize = s => s.toLowerCase().replaceAll("ё", "е").trim();
    const cards = Array.from(document.querySelectorAll(".card"), element => ({
        element,
        text: normalize(Array.from(element.querySelectorAll("small,strong,.summary,dd"), n => n.textContent).join(" "))
    }));
    toolbar.hidden = false;
    function filter() {
        let visible = 0;
        const words = normalize(query.value).split(/\s+/);
        for (const {element, text} of cards) {
            const matches = !category.value || element.dataset.group === category.value;
            element.hidden = !matches || !words.every(term => text.includes(term));
            if (!element.hidden) visible++;
        }
        count.textContent = visible + " / " + cards.length;
        empty.hidden = visible !== 0;
    }
    function clear() {
        query.value = "";
        category.value = "";
        filter();
    }
    function revealAnchor() {
        const entry = document.getElementById(location.hash.slice(1));
        if (entry?.matches(".card")) {
            if (entry.hidden) clear();
            entry.open = true;
            entry.scrollIntoView({block: "center"});
        }
    }
    empty.querySelector("button").addEventListener("click", () => {
        clear();
        query.focus();
    });
    query.addEventListener("input", filter);
    category.addEventListener("change", filter);
    window.addEventListener("pageshow", filter);
    window.addEventListener("hashchange", revealAnchor);
    filter();
    revealAnchor();
}

if (document.getElementById("scenes")) enableGallery();
if (document.querySelector(".filters")) enableFilters();
