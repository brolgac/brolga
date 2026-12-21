class Widget extends Thread {
    int stop;
    void stop(int value) { stop = value; }
    int oldMethod() { return 1; }
}

class Calls {
    static int callStopMethod() {
        Widget widget = new Widget();
        widget.stop(42);
        return 0;
    }
    static int callStopField() {
        return new Widget().stop;
    }
    static int callOldMethod() {
        return new Widget().oldMethod();
    }
    static int call() {
        return callStopMethod() + callStopField() + callOldMethod();
    }
}
