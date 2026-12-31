package io.rebble.libpebblecommon.js

/**
 * The `XMLHttpRequest` developers write against, on top of the `_XMLHTTPRequestManager`
 * interface. Shared by PKJS on both platforms and by every [JsEngine] context.
 */
internal const val XML_HTTP_REQUEST_JS = """
class XMLHttpRequest {
    static _instances = new Map();
    static _lastEvents = ["loadend", "error", "abort", "timeout"];

    static UNSENT = 0;
    static OPENED = 1;
    static HEADERS_RECEIVED = 2;
    static LOADING = 3;
    static DONE = 4;

    readyState = XMLHttpRequest.UNSENT;
    /**
     * @type {("arraybuffer" | "blob" | "document" | "json" | "text" | "")}
     */
    responseType = "";
    timeout = 0;
    status = 0;
    statusText = "";
    // Scripts set handlers on it, so it has to exist.
    upload = { addEventListener() {}, removeEventListener() {} };
    _overrideMimeType = null;
    _listeners = new Map();

    constructor() {
        this._instanceID = _XMLHTTPRequestManager.getXHRInstanceID();
        XMLHttpRequest._instances.set(this._instanceID, this);
    }

    addEventListener(type, listener) {
        if (!this._listeners.has(type)) {
            this._listeners.set(type, []);
        }
        this._listeners.get(type).push(listener);
    }

    removeEventListener(type, listener) {
        if (this._listeners.has(type)) {
            const listeners = this._listeners.get(type);
            const index = listeners.indexOf(listener);
            if (index !== -1) {
                listeners.splice(index, 1);
            }
        }
    }

    open(method, url, async = true, user, password) {
        if (!user) {
            user = "";
        }
        if (!password) {
            password = "";
        }
        if (!method) {
            throw new Error("SyntaxError: Method is required.");
        }
        if (!url) {
            throw new Error("SyntaxError: URL is required.");
        }
        // Set here rather than from the host: send() checks it on the very next line of script,
        // and a host-side eval cannot land before this call returns.
        this.readyState = XMLHttpRequest.OPENED;
        XMLHttpRequest._instances.set(this._instanceID, this);
        _XMLHTTPRequestManager.open(this._instanceID, method, url, async, user, password);
        this._dispatchEvent("readystatechange", { type: "readystatechange" });
    }

    setRequestHeader(header, value) {
        _XMLHTTPRequestManager.setRequestHeader(this._instanceID, header, value);
    }

    getAllResponseHeaders() {
        if (this.readyState < XMLHttpRequest.HEADERS_RECEIVED) {
            throw new Error("InvalidStateError: The object is in an invalid state (not sent).");
        }
        return Object.entries(this.responseHeaders)
            .map(([key, value]) => `${'$'}{key}: ${'$'}{value}`)
            .join("\r\n");
    }

    getResponseHeader(header) {
        if (this.readyState < XMLHttpRequest.HEADERS_RECEIVED) {
            throw new Error("InvalidStateError: The object is in an invalid state (not sent).");
        }
        return this.responseHeaders[header.toLowerCase()] || null;
    }

    overrideMimeType(mime) {
        this._overrideMimeType = String(mime);
    }

    send(data) {
        if (this.readyState !== XMLHttpRequest.OPENED) {
            throw new Error("InvalidStateError: The object is in an invalid state (not opened).");
        }
        if (this.responseType === "document" && typeof DOMParser === "undefined") {
            throw new Error("The document response type is not supported.");
        }
        // The bridge carries strings, so binary crosses as base64 both ways.
        let binary = false;
        if (data instanceof ArrayBuffer || ArrayBuffer.isView(data)) {
            const bytes = data instanceof ArrayBuffer
                ? new Uint8Array(data)
                : new Uint8Array(data.buffer, data.byteOffset, data.byteLength);
            data = XMLHttpRequest._toBase64(bytes);
            binary = true;
        }
        const asBytes = this.responseType === "blob" || this._userDefinedCharset();
        const hostType = asBytes ? "arraybuffer" : this.responseType === "document" ? "text" : this.responseType;
        const result = _XMLHTTPRequestManager.send(this._instanceID, hostType, data, binary, this.timeout >>> 0);
        // A synchronous request is answered by the call itself.
        if (result != null) this._completeSync(JSON.parse(result));
    }

    _completeSync(result) {
        if (result.type === "load") {
            this._onResponseComplete(result.headers, result.status, result.statusText, result.body);
        }
        if (result.notAllowed) this._notAllowed = true;
        this.readyState = XMLHttpRequest.DONE;
        this._dispatchEvent("readystatechange", { type: "readystatechange" });
        this._dispatchEvent(result.type, { type: result.type });
        if (result.type === "load") this._dispatchEvent("loadend", { type: "loadend" });
    }

    abort() {
        _XMLHTTPRequestManager.abort(this._instanceID);
    }

    /** The old way to read binary as text: each byte becomes one character. */
    _userDefinedCharset() {
        return this._overrideMimeType !== null && /x-user-defined/i.test(this._overrideMimeType) &&
            (this.responseType === "" || this.responseType === "text");
    }

    static _toBase64(bytes) {
        let binary = "";
        for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
        return btoa(binary);
    }

    static _fromBase64(base64) {
        const binary = atob(base64);
        const bytes = new Uint8Array(binary.length);
        for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
        return bytes;
    }

    _onResponseComplete(responseHeaders, status, statusText, body) {
        this.responseHeaders = responseHeaders;
        this.status = status;
        this.statusText = statusText;
        const type = this._overrideMimeType || responseHeaders["content-type"] || "";
        switch (this.responseType) {
            case "arraybuffer":
                this.responseText = null;
                this.response = XMLHttpRequest._fromBase64(body).buffer;
                break;
            case "blob":
                this.response = typeof Blob === "function" ? new Blob([XMLHttpRequest._fromBase64(body)], { type }) : null;
                break;
            case "document":
                this.response = new DOMParser().parseFromString(body, /html/i.test(type) ? "text/html" : "text/xml");
                break;
            case "json":
                this.responseText = body;
                try {
                    this.response = JSON.parse(body);
                } catch (e) {
                    console.error("JSON parse error:", e);
                    this._dispatchEvent("error", {
                        type: "error",
                        target: this,
                        message: "JSON parse error: " + e.message,
                    });
                    this.response = null;
                }
                break;
            default: // "text" or ""
                if (this._userDefinedCharset()) {
                    const bytes = XMLHttpRequest._fromBase64(body);
                    let text = "";
                    for (let i = 0; i < bytes.length; i++) {
                        text += String.fromCharCode(bytes[i] < 0x80 ? bytes[i] : 0xF700 + bytes[i]);
                    }
                    body = text;
                }
                this.response = body;
                this.responseText = body;
                break;
        }
    }

    _dispatchEvent(type, event) {
        event.target = this;
        event.currentTarget = this;
        if (this._listeners.has(type)) {
            const listeners = this._listeners.get(type);
            for (const listener of listeners) {
                listener.call(this, event);
            }
        }
        switch (type) {
            case "load":
                this.onload && this.onload(event);
                break;
            case "loadend":
                this.onloadend && this.onloadend(event);
                break;
            case "loadstart":
                this.onloadstart && this.onloadstart(event);
                break;
            case "error":
                this.onerror && this.onerror(event);
                break;
            case "abort":
                this.onabort && this.onabort(event);
                break;
            case "progress":
                this.onprogress && this.onprogress(event);
                break;
            case "readystatechange":
                this.onreadystatechange && this.onreadystatechange(event);
                break;
            case "timeout":
                this.ontimeout && this.ontimeout(event);
                break;
            default:
                console.warn("XHR - Unknown event type:", type);
                break;
        }
        // The host forgets a finished request too; open() registers it again.
        if (this.readyState === XMLHttpRequest.DONE && XMLHttpRequest._lastEvents.includes(type)) {
            XMLHttpRequest._instances.delete(this._instanceID);
        }
    }
}

globalThis.XMLHttpRequest = XMLHttpRequest;
"""
