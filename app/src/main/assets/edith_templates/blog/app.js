const posts = [
    { id: 1, title: "Coding on Android: Is it possible?", date: "Oct 24, 2023", read: "5 min", tag: "Guide", content: "Yes, you absolutely can! With tools like Termux, Acode, and GitHub mobile, your phone is a powerful dev machine. Let's explore the setup." },
    { id: 2, title: "Top 5 Code Editors for Mobile", date: "Nov 02, 2023", read: "3 min", tag: "Tools", content: "Acode, Spck Editor, Replit... choosing the right one depends on your workflow. I prefer Acode for its speed and simplicity." },
    { id: 3, title: "Git Workflow on Phone", date: "Nov 15, 2023", read: "7 min", tag: "Git", content: "Managing repositories on mobile used to be hard. Now with Termux and proper SSH keys, pushing code is seamless." },
    { id: 4, title: "Building a PWA on a Phone", date: "Dec 01, 2023", read: "6 min", tag: "Tutorial", content: "You don't need a laptop to build a PWA. Just a browser, a code editor, and some creativity. Here is how I built my first one." },
    { id: 5, title: "Why I switched to mobile coding", date: "Dec 10, 2023", read: "4 min", tag: "Lifestyle", content: "It's about freedom. Being able to fix a bug while traveling or sitting in a cafe is a superpower." },
    { id: 6, title: "Tailwind CSS on Mobile", date: "Dec 20, 2023", read: "5 min", tag: "Frontend", content: "Tailwind works great on mobile. Just use the CDN link and you are ready to style your apps instantly." }
];

const app = document.getElementById('app');

function renderHome(filter = 'All', search = '') {
    const filtered = posts.filter(p => 
        (filter === 'All' || p.tag === filter) && 
        (p.title.toLowerCase().includes(search.toLowerCase()))
    );

    const tags = ['All', ...new Set(posts.map(p => p.tag))];

    app.innerHTML = `
        <div class="mb-8">
            <h1 class="text-3xl font-bold mb-4">Latest Posts</h1>
            <input type="text" id="search" placeholder="Search posts..." value="${search}" class="w-full p-3 border rounded-lg mb-4 focus:ring-2 focus:ring-indigo-500 outline-none">
            <div class="flex gap-2 overflow-x-auto pb-2">
                ${tags.map(t => `<button onclick="filterPosts('${t}')" class="filter-chip px-4 py-1 rounded-full border text-sm whitespace-nowrap ${t === filter ? 'active' : 'bg-white'}">${t}</button>`).join('')}
            </div>
        </div>
        <div class="grid gap-4">
            ${filtered.map(p => `
                <a href="#post-${p.id}" class="block p-5 bg-white rounded-xl shadow-sm border border-slate-100 hover:shadow-md transition">
                    <span class="text-xs font-semibold text-indigo-600 uppercase tracking-wider">${p.tag}</span>
                    <h2 class="text-lg font-bold mt-1">${p.title}</h2>
                    <p class="text-slate-500 text-sm mt-2">${p.date} • ${p.read}</p>
                </a>
            `).join('')}
        </div>
    `;

    document.getElementById('search').addEventListener('input', (e) => renderHome(filter, e.target.value));
}

function renderPost(id) {
    const post = posts.find(p => p.id === parseInt(id));
    if (!post) { window.location.hash = ''; return; }

    app.innerHTML = `
        <a href="#" class="text-indigo-600 mb-4 inline-block">&larr; Back to home</a>
        <article class="prose max-w-none">
            <span class="text-indigo-600 font-bold">${post.tag}</span>
            <h1 class="text-3xl mt-2">${post.title}</h1>
            <p class="text-slate-500 text-sm mb-6">${post.date} • ${post.read}</p>
            <div class="text-slate-700 leading-relaxed">${post.content}</div>
        </article>
    `;
}

window.filterPosts = (tag) => renderHome(tag);

function router() {
    const hash = window.location.hash;
    if (hash.startsWith('#post-')) {
        renderPost(hash.split('-')[1]);
    } else {
        renderHome();
    }
}

window.addEventListener('hashchange', router);
router();
