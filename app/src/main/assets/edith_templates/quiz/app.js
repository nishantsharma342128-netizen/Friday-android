const questions = [
    { q: "What does HTML stand for?", a: ["HyperText Markup Language", "HighText Machine Language", "HyperTool Multi Language", "None of the above"], correct: 0 },
    { q: "Which property is used to change text color in CSS?", a: ["font-color", "text-color", "color", "fg-color"], correct: 2 },
    { q: "How do you declare a variable in JS?", a: ["var", "let", "const", "All of the above"], correct: 3 },
    { q: "Which symbol is used for comments in Python?", a: ["//", "/*", "#", "<!--"], correct: 2 },
    { q: "Which tag is used to link a JS file?", a: ["<script>", "<js>", "<link>", "<javascript>"], correct: 0 },
    { q: "What is the output of '2' + 2 in JS?", a: ["4", "22", "Error", "NaN"], correct: 1 },
    { q: "Which CSS property centers text?", a: ["text-align: center", "align: center", "center: text", "margin: auto"], correct: 0 },
    { q: "Python lists are defined using?", a: ["()", "{}", "[]", "<>"], correct: 2 },
    { q: "Which is not a JS framework?", a: ["React", "Vue", "Angular", "Python"], correct: 3 },
    { q: "What does CSS stand for?", a: ["Cascading Style Sheets", "Computer Style Sheets", "Creative Style Sheets", "Code Style Sheets"], correct: 0 }
];

let currentQ = 0;
let score = 0;
let timer;
let timeLeft = 15;
let canAnswer = true;

const qText = document.getElementById('question-text');
const optContainer = document.getElementById('options-container');
const qCount = document.getElementById('question-count');
const timerEl = document.getElementById('timer');
const progBar = document.getElementById('progress-bar');
const highScoreEl = document.getElementById('high-score');

// Load High Score
highScoreEl.innerText = localStorage.getItem('quizHighScore') || 0;

function startTimer() {
    timeLeft = 15;
    timerEl.innerText = timeLeft + 's';
    timer = setInterval(() => {
        timeLeft--;
        timerEl.innerText = timeLeft + 's';
        if (timeLeft <= 0) {
            clearInterval(timer);
            handleAnswer(-1); // Timeout
        }
    }, 1000);
}

function loadQuestion() {
    canAnswer = true;
    clearInterval(timer);
    startTimer();
    
    if (currentQ >= questions.length) {
        endQuiz();
        return;
    }

    const q = questions[currentQ];
    qText.innerText = q.q;
    qCount.innerText = `Question ${currentQ + 1}/${questions.length}`;
    progBar.style.width = `${(currentQ / questions.length) * 100}%`;
    
    optContainer.innerHTML = '';
    q.a.forEach((opt, idx) => {
        const btn = document.createElement('button');
        btn.className = 'option-btn';
        btn.innerText = opt;
        btn.onclick = () => handleAnswer(idx);
        optContainer.appendChild(btn);
    });
}

function handleAnswer(idx) {
    if (!canAnswer) return;
    canAnswer = false;
    clearInterval(timer);

    const correctIdx = questions[currentQ].correct;
    const buttons = optContainer.querySelectorAll('.option-btn');

    if (idx === correctIdx) {
        score++;
        buttons[idx].classList.add('correct');
    } else {
        if (idx !== -1) buttons[idx].classList.add('wrong');
        buttons[correctIdx].classList.add('correct');
    }

    setTimeout(() => {
        currentQ++;
        loadQuestion();
    }, 1000);
}

function endQuiz() {
    document.getElementById('quiz-screen').classList.add('hidden');
    document.getElementById('result-screen').classList.remove('hidden');
    document.getElementById('final-score').innerText = score;
    
    const emoji = score > 7 ? '🏆' : score > 4 ? '😊' : '😅';
    document.getElementById('result-emoji').innerText = emoji;

    const hs = localStorage.getItem('quizHighScore') || 0;
    if (score > hs) {
        localStorage.setItem('quizHighScore', score);
        highScoreEl.innerText = score;
    }
}

function restartQuiz() {
    currentQ = 0;
    score = 0;
    document.getElementById('quiz-screen').classList.remove('hidden');
    document.getElementById('result-screen').classList.add('hidden');
    loadQuestion();
}

// Init
loadQuestion();
