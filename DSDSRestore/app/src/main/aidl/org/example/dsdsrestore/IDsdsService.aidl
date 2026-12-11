package org.example.dsdsrestore;

interface IDsdsService {
    String inspect() = 1;
    String scanMtkApi() = 2;
    void destroy() = 16777114;
}
