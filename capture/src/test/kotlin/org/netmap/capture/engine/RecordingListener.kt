package org.netmap.capture.engine

import java.util.Collections

class RecordingListener : EngineListener {
    val started: MutableList<Flow> = Collections.synchronizedList(ArrayList())
    val payloads: MutableList<Pair<Flow, ByteArray>> = Collections.synchronizedList(ArrayList())
    val dns: MutableList<Pair<Flow, ByteArray>> = Collections.synchronizedList(ArrayList())
    val closed: MutableList<Flow> = Collections.synchronizedList(ArrayList())

    override fun onFlowStarted(flow: Flow) { started += flow }
    override fun onFlowPayload(flow: Flow, data: ByteArray) { payloads += flow to data }
    override fun onDnsResponse(flow: Flow, payload: ByteArray) { dns += flow to payload }
    override fun onFlowClosed(flow: Flow) { closed += flow }
}
