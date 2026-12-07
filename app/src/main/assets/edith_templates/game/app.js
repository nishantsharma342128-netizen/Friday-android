const canvas = document.getElementById('gameCanvas');
const ctx = canvas.getContext('2d');
const startScreen = document.getElementById('start-screen');
const gameOverScreen = document.getElementById('game-over-screen');
const startBtn = document.getElementById('start-btn');
const restartBtn = document.getElementById('restart-btn');
const scoreEl = document.getElementById('score');
const livesEl = document.getElementById('lives');
const bestScoreEl = document.getElementById('best-score-display');
const finalScoreEl = document.getElementById('final-score');

let gameRunning = false;
let score = 0;
let lives = 3;
let bestScore = localStorage.getItem('bugBestScore') || 0;
let bugs = [];
let basket = { x: 0, y: 0, width: 80, height: 20 };
let speed = 2;
let frameCount = 0;

bestScoreEl.textContent = bestScore;

function resize() {
    canvas.width = window.innerWidth;
    canvas.height = window.innerHeight;
    basket.y = canvas.height - 50;
    basket.x = canvas.width / 2 - basket.width / 2;
}

window.addEventListener('resize', resize);
resize();

// Controls
window.addEventListener('mousemove', (e) => {
    basket.x = e.clientX - basket.width / 2;
});

window.addEventListener('touchmove', (e) => {
    basket.x = e.touches[0].clientX - basket.width / 2;
});

function spawnBug() {
    const size = 30;
    bugs.push({
        x: Math.random() * (canvas.width - size),
        y: -size,
        size: size,
        speed: speed + Math.random() * 2
    });
}

function update() {
    if (!gameRunning) return;

    frameCount++;
    if (frameCount % 60 === 0) spawnBug();

    bugs.forEach((bug, index) => {
        bug.y += bug.speed;

        // Collision
        if (
            bug.y + bug.size > basket.y &&
            bug.x < basket.x + basket.width &&
            bug.x + bug.size > basket.x
        ) {
            bugs.splice(index, 1);
            score += 10;
            scoreEl.textContent = score;
            speed += 0.1;
        } 
        // Missed
        else if (bug.y > canvas.height) {
            bugs.splice(index, 1);
            lives--;
            livesEl.textContent = lives;
            if (lives <= 0) endGame();
        }
    });

    draw();
    requestAnimationFrame(update);
}

function draw() {
    ctx.clearRect(0, 0, canvas.width, canvas.height);

    // Draw Basket
    ctx.fillStyle = '#4ade80';
    ctx.shadowBlur = 15;
    ctx.shadowColor = '#4ade80';
    ctx.fillRect(basket.x, basket.y, basket.width, basket.height);
    ctx.shadowBlur = 0;

    // Draw Bugs
    ctx.fillStyle = '#f87171';
    bugs.forEach(bug => {
        ctx.fillRect(bug.x, bug.y, bug.size, bug.size);
    });
}

function endGame() {
    gameRunning = false;
    if (score > bestScore) {
        bestScore = score;
        localStorage.setItem('bugBestScore', bestScore);
        bestScoreEl.textContent = bestScore;
    }
    finalScoreEl.textContent = score;
    gameOverScreen.classList.remove('hidden');
    gameOverScreen.classList.add('flex');
}

function startGame() {
    score = 0;
    lives = 3;
    speed = 2;
    bugs = [];
    scoreEl.textContent = score;
    livesEl.textContent = lives;
    gameRunning = true;
    startScreen.classList.add('hidden');
    gameOverScreen.classList.add('hidden');
    update();
}

startBtn.addEventListener('click', startGame);
restartBtn.addEventListener('click', startGame);
