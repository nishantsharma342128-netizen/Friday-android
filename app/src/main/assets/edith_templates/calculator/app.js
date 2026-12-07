let currentInput = '0';
let history = JSON.parse(localStorage.getItem('calcHistory')) || [];

const displayElement = document.getElementById('display');
const historyElement = document.getElementById('history');
const historyListElement = document.getElementById('historyList');

function updateDisplay() {
    displayElement.innerText = currentInput;
}

function renderHistory() {
    historyListElement.innerHTML = history.slice(-5).reverse().map(item => `
        <div class="flex justify-between border-b border-gray-700 py-1">
            <span>${item.expr}</span>
            <span class="text-orange-500 font-bold">= ${item.res}</span>
        </div>
    `).join('');
}

function appendNumber(num) {
    if (currentInput === '0' && num !== '.') currentInput = num;
    else currentInput += num;
    updateDisplay();
}

function appendOperator(op) {
    const lastChar = currentInput.slice(-1);
    if (['+', '-', '*', '/', '%'].includes(lastChar)) {
        currentInput = currentInput.slice(0, -1) + op;
    } else {
        currentInput += op;
    }
    updateDisplay();
}

function clearDisplay() {
    currentInput = '0';
    updateDisplay();
    historyElement.innerText = '';
}

function deleteLast() {
    if (currentInput.length > 1) {
        currentInput = currentInput.slice(0, -1);
    } else {
        currentInput = '0';
    }
    updateDisplay();
}

function calculate() {
    try {
        // Safe evaluation using Function constructor instead of eval
        const result = new Function('return ' + currentInput.replace(/×/g, '*').replace(/÷/g, '/'))();
        historyElement.innerText = currentInput + ' =';
        
        // Save to history
        history.push({ expr: currentInput, res: result });
        localStorage.setItem('calcHistory', JSON.stringify(history));
        
        currentInput = result.toString();
        updateDisplay();
        renderHistory();
    } catch (e) {
        currentInput = 'Error';
        updateDisplay();
        setTimeout(clearDisplay, 1500);
    }
}

// Keyboard support
document.addEventListener('keydown', (e) => {
    if (e.key >= '0' && e.key <= '9') appendNumber(e.key);
    if (e.key === '.') appendNumber('.');
    if (['+', '-', '*', '/'].includes(e.key)) appendOperator(e.key);
    if (e.key === 'Enter') calculate();
    if (e.key === 'Backspace') deleteLast();
    if (e.key === 'Escape') clearDisplay();
});

// Init
renderHistory();
updateDisplay();
