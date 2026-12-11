package org.example.dsdsrestore;

interface IDsdsService {
    String inspect() = 1;
    boolean canEnableDsds() = 2;
    String enableDsds() = 3;
    void destroy() = 16777114;
}
