package com.example.screenaudiorecorder.recorder

interface RecorderEngine {
    /** 오디오 입력을 열지 못해 소리 없이 녹화 중이면 메시지 */
    val warning: String?
    fun start()
    fun pause()
    fun resume()
    /** 녹화를 마무리한다. 파일이 정상 생성되면 true */
    fun stop(): Boolean
}
