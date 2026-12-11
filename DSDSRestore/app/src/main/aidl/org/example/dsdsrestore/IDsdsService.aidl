package org.example.dsdsrestore;

interface IDsdsService {
    String inspect();
    boolean canEnableDsds();
    String enableDsds();
    void destroy() = 16777114;
}
