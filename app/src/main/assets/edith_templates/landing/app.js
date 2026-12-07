document.addEventListener('DOMContentLoaded', () => {
    // FAQ Accordion
    const faqItems = document.querySelectorAll('.faq-item');
    
    faqItems.forEach(item => {
        const button = item.querySelector('button');
        const content = item.querySelector('p');
        
        button.addEventListener('click', () => {
            const isHidden = content.classList.contains('hidden');
            
            // Close others
            faqItems.forEach(i => {
                i.querySelector('p').classList.add('hidden');
                i.querySelector('span').textContent = '+';
            });
            
            if(isHidden) {
                content.classList.remove('hidden');
                button.querySelector('span').textContent = '-';
            }
        });
    });

    // Simple fade-in animation on scroll
    const observer = new IntersectionObserver((entries) => {
        entries.forEach(entry => {
            if (entry.isIntersecting) {
                entry.target.classList.add('opacity-100');
            }
        });
    });

    document.querySelectorAll('.glass-card').forEach(card => {
        card.classList.add('opacity-0', 'transition-opacity', 'duration-1000');
        observer.observe(card);
    });
});
