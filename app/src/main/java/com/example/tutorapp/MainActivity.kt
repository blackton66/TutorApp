package com.example.tutorapp

import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

data class Student(
    val name: String,
    var totalLessons: Int = 0,
    var paidCash: Double = 0.0,
    var paidCard: Double = 0.0
) {
    fun totalPaid(): Double = paidCash + paidCard
    fun remainingLessons(pricePerLesson: Double): Int {
        return (totalPaid() / pricePerLesson).toInt()
    }
}

class MainActivity : AppCompatActivity() {
    
    private lateinit var studentNameInput: EditText
    private lateinit var lessonPriceInput: EditText
    private lateinit var cashAmountInput: EditText
    private lateinit var cardAmountInput: EditText
    private lateinit var addStudentBtn: Button
    private lateinit var addPaymentBtn: Button
    private lateinit var studentsList: RecyclerView
    private lateinit var statusText: TextView
    
    private val students = mutableListOf<Student>()
    private var currentPricePerLesson: Double = 1500.0
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        
        studentNameInput = findViewById(R.id.studentNameInput)
        lessonPriceInput = findViewById(R.id.lessonPriceInput)
        cashAmountInput = findViewById(R.id.cashAmountInput)
        cardAmountInput = findViewById(R.id.cardAmountInput)
        addStudentBtn = findViewById(R.id.addStudentBtn)
        addPaymentBtn = findViewById(R.id.addPaymentBtn)
        studentsList = findViewById(R.id.studentsList)
        statusText = findViewById(R.id.statusText)
        
        studentsList.layoutManager = LinearLayoutManager(this)
        updateStudentsList()
        
        addStudentBtn.setOnClickListener {
            val name = studentNameInput.text.toString().trim()
            if (name.isNotEmpty()) {
                students.add(Student(name))
                studentNameInput.text.clear()
                updateStudentsList()
                showToast("Ученик '$name' добавлен")
            } else {
                showToast("Введите имя ученика")
            }
        }
        
        lessonPriceInput.setText(currentPricePerLesson.toInt().toString())
        lessonPriceInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                try {
                    currentPricePerLesson = lessonPriceInput.text.toString().toDouble()
                } catch (e: Exception) {
                    lessonPriceInput.setText(currentPricePerLesson.toInt().toString())
                }
            }
        }
        
        addPaymentBtn.setOnClickListener {
            val studentName = studentNameInput.text.toString().trim()
            val cashStr = cashAmountInput.text.toString()
            val cardStr = cardAmountInput.text.toString()
            
            if (studentName.isEmpty()) {
                showToast("Выберите или введите имя ученика")
                return@setOnClickListener
            }
            
            val student = students.find { it.name == studentName }
            if (student != null) {
                val cash = if (cashStr.isNotEmpty()) cashStr.toDouble() else 0.0
                val card = if (cardStr.isNotEmpty()) cardStr.toDouble() else 0.0
                
                student.paidCash += cash
                student.paidCard += card
                student.totalLessons += ((cash + card) / currentPricePerLesson).toInt()
                
                cashAmountInput.text.clear()
                cardAmountInput.text.clear()
                updateStudentsList()
                showToast("Оплата добавлена для ${student.name}")
            } else {
                showToast("Ученик не найден. Сначала добавьте его.")
            }
        }
        
        updateStatus()
    }
    
    private fun updateStudentsList() {
        val adapter = StudentsAdapter(students, currentPricePerLesson)
        studentsList.adapter = adapter
        updateStatus()
    }
    
    private fun updateStatus() {
        val totalStudents = students.size
        val totalRevenue = students.sumOf { it.totalPaid() }
        statusText.text = "Всего учеников: $totalStudents | Общий доход: ₽${"%.2f".format(totalRevenue)}"
    }
    
    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}