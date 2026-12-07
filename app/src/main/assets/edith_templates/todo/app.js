document.addEventListener('DOMContentLoaded', () => {
    const todoForm = document.getElementById('todoForm');
    const todoInput = document.getElementById('todoInput');
    const todoList = document.getElementById('todoList');
    const filterBtns = document.querySelectorAll('.filter-btn');
    const emptyState = document.getElementById('emptyState');
    const themeToggle = document.getElementById('themeToggle');
    const themeIcon = document.getElementById('themeIcon');

    let todos = JSON.parse(localStorage.getItem('todos')) || [];
    let currentFilter = 'all';

    // Theme Logic
    if (localStorage.theme === 'dark' || (!('theme' in localStorage) && window.matchMedia('(prefers-color-scheme: dark)').matches)) {
        document.documentElement.classList.add('dark');
        themeIcon.innerText = '☀️';
    } else {
        document.documentElement.classList.remove('dark');
        themeIcon.innerText = '🌙';
    }

    themeToggle.addEventListener('click', () => {
        document.documentElement.classList.toggle('dark');
        localStorage.theme = document.documentElement.classList.contains('dark') ? 'dark' : 'light';
        themeIcon.innerText = document.documentElement.classList.contains('dark') ? '☀️' : '🌙';
    });

    // Render Logic
    function render() {
        todoList.innerHTML = '';
        const filtered = todos.filter(t => {
            if (currentFilter === 'active') return !t.done;
            if (currentFilter === 'done') return t.done;
            return true;
        });

        if (filtered.length === 0) {
            emptyState.classList.remove('hidden');
        } else {
            emptyState.classList.add('hidden');
            filtered.forEach((todo, index) => {
                const card = document.createElement('div');
                card.className = `task-card bg-white dark:bg-gray-800 p-4 rounded-xl shadow-sm flex items-center gap-3 priority-${todo.priority || 'medium'} ${todo.done ? 'done' : ''}`;
                card.innerHTML = `
                    <input type="checkbox" ${todo.done ? 'checked' : ''} class="w-6 h-6 rounded-full cursor-pointer">
                    <div class="flex-1">
                        <p class="task-text text-gray-800 dark:text-white font-medium">${todo.text}</p>
                        <p class="text-xs text-gray-400">${todo.date}</p>
                    </div>
                    <button class="delete-btn text-red-500 p-2">🗑️</button>
                `;

                card.querySelector('input').addEventListener('change', () => toggleTodo(todo.id));
                card.querySelector('.delete-btn').addEventListener('click', () => deleteTodo(todo.id));
                todoList.appendChild(card);
            });
        }
    }

    // Actions
    todoForm.addEventListener('submit', (e) => {
        e.preventDefault();
        const text = todoInput.value.trim();
        if (!text) return;

        const newTodo = {
            id: Date.now(),
            text,
            done: false,
            date: new Date().toLocaleDateString(),
            priority: 'medium'
        };

        todos.push(newTodo);
        saveAndRender();
        todoInput.value = '';
    });

    function toggleTodo(id) {
        todos = todos.map(t => t.id === id ? { ...t, done: !t.done } : t);
        saveAndRender();
    }

    function deleteTodo(id) {
        todos = todos.filter(t => t.id !== id);
        saveAndRender();
    }

    filterBtns.forEach(btn => {
        btn.addEventListener('click', () => {
            filterBtns.forEach(b => b.classList.remove('active-filter'));
            btn.classList.add('active-filter');
            currentFilter = btn.dataset.filter;
            render();
        });
    });

    function saveAndRender() {
        localStorage.setItem('todos', JSON.stringify(todos));
        render();
    }

    render();
});
