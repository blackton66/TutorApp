package com.example.tutorapp

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class StudentsAdapter(
    private val students: List<Student>,
    private val pricePerLesson: Double
) : RecyclerView.Adapter<StudentsAdapter.StudentViewHolder>() {

    class StudentViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val nameText: TextView = view.findViewById(R.id.studentName)
        val lessonsText: TextView = view.findViewById(R.id.studentLessons)
        val cashText: TextView = view.findViewById(R.id.studentCash)
        val cardText: TextView = view.findViewById(R.id.studentCard)
        val totalText: TextView = view.findViewById(R.id.studentTotal)
        val remainingText: TextView = view.findViewById(R.id.studentRemaining)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StudentViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_student, parent, false)
        return StudentViewHolder(view)
    }

    override fun onBindViewHolder(holder: StudentViewHolder, position: Int) {
        val student = students[position]
        holder.nameText.text = student.name
        holder.lessonsText.text = "Занятий: ${student.totalLessons}"
        holder.cashText.text = "Нал: ₽${"%.2f".format(student.paidCash)}"
        holder.cardText.text = "Безнал: ₽${"%.2f".format(student.paidCard)}"
        holder.totalText.text = "Всего: ₽${"%.2f".format(student.totalPaid())}"
        
        val remaining = student.remainingLessons(pricePerLesson)
        holder.remainingText.text = "Оплачено занятий: $remaining"
    }

    override fun getItemCount() = students.size
}