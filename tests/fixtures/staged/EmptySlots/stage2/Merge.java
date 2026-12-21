interface Merge extends Left, Right {
    default int k() {
        return 3;
    }
}

class BothMerged extends Both implements Merge {}
