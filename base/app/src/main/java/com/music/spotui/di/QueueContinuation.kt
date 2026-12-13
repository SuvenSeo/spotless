package com.music.spotui.di

/** Main-thread ownership of one song-radio request. A repeated track is a distinct occurrence. */
internal class QueueContinuation<T : Any> {
    class Ticket<T : Any>(val seed: T)
    private var owner: Ticket<T>? = null

    fun start(seed: T): Ticket<T> = Ticket(seed).also { owner = it }
    fun cancel() { owner = null }
    fun isCurrent(ticket: Ticket<T>): Boolean = owner === ticket
    fun owns(item: T?): Boolean = item != null && owner?.seed === item
    fun accepts(ticket: Ticket<T>, current: T?, last: T?, allowed: Boolean): Boolean =
        owner === ticket && allowed && ticket.seed === current && current === last
}
