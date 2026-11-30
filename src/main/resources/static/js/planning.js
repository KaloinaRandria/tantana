// Planning : cocher / decocher un type d'evenement recharge la page avec le filtre.
(function () {
    const form = document.getElementById('filtres-planning');
    if (!form) {
        return;
    }
    form.addEventListener('change', function (e) {
        if (e.target.matches('input[type="checkbox"]')) {
            form.submit();
        }
    });
})();
