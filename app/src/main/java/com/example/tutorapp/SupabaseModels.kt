package com.example.tutorapp

import kotlinx.serialization.Serializable

@Serializable
data class StudentRemote(
    val id: Long? = null,
    val name: String,
    val price_per_lesson: Double = 0.0,
    val total_lessons_paid: Int = 0,
    val total_lessons_spent: Int = 0,
    val is_archived: Boolean = false,
    val updated_at: String? = null,
    val is_deleted: Boolean = false,
    val phone: String? = null,
    val last_name: String? = null,
    val parent_name: String? = null,
    val parent_telegram_chat_id: String? = null,
    val group_price_per_lesson: Double? = null,
    val frozen_until: String? = null
)

@Serializable
data class LessonRemote(
    val id: Long? = null,
    val student_id: Long,
    val student_ids: String? = null,
    val date: String,
    val time: String,
    val duration_minutes: Int = 60,
    val is_group: Boolean = false,
    val group_name: String? = null,
    val status: Int = 0,
    val note: String? = null,
    val repeat_rule: String? = null,
    val series_id: String? = null,
    val group_price_total: Double? = null,
    val is_auto_generated: Boolean = false,
    val updated_at: String? = null,
    val is_deleted: Boolean = false
)

@Serializable
data class PaymentRemote(
    val id: Long? = null,
    val student_id: Long,
    val amount: Double = 0.0,
    val type: String = "CASH",
    val lessons_count: Int = 0,
    val date: String,
    val comment: String? = null,
    val updated_at: String? = null,
    val is_deleted: Boolean = false
)