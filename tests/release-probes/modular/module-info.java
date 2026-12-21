module app {
    exports app;

    uses app.Greeter;

    provides app.Greeter with app.English;
}
