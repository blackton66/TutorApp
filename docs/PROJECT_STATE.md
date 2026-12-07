# I.Tutor — состояние проекта

## Приложения
- Android: TutorApp, пакет com.example.tutorapp, View+Room+WorkManager+Supabase.
- Desktop: TutorDesktop, пакет ru.itutor.desktop, Compose Multiplatform 1.7.3 / Kotlin 2.0.21 / JDK 17.
- Веб: Netlify itutor-zapis, страницы index.html (запись) и parent.html (кабинет родителя).

## Облако (единый контракт)
- URL: https://slsrantwlvtfdgbbfuxd.supabase.co (константы в SupabaseConfig / bank/BankNet / веб-страницах).
- Таблицы: students, lessons, payments, price_history, waitlist, parent_access, booking_requests, booking_config.
- students.birth_date — дата рождения (одна колонка на обе платформы).
- parent_access.intent_amount/intent_at/intent_note — намерение оплаты из кабинета.
- Мягкое удаление is_deleted; архив is_archived.
- Статусы занятий: 0 план, 1 проведено, 2 отмена, 3 штраф, 4 личное; billable = 1 или 3.
- Оплаты: kind PAYMENT/REFUND/ADJUSTMENT; type CASH/TRANSFER.
- Каждая запись ставит updated_at (yyyy-MM-dd'T'HH:mm:ss) и updated_by (метка устройства).
- Частичные правки — ТОЛЬКО PATCH (Writer: upsert с entityId>0 = PATCH; patch_token = PATCH по токену).
  Полный upsert — только полными строками (бэкапы/импорт), иначе 23502.

## Реализовано
Android: ученики/расписание/финансы/возвраты/заморозка/лист ожидания/кабинет/заявки/отчёты TG+MAX,
автопроведение/сгорание/журнал/дайджест, PIN, автобэкапы, банк-пуши + реестр плательщиков,
автослушатель уведомлений и SMS, дата рождения в диалоге ученика и в меню.
Desktop: дашборд, ученики+карточка(возраст, QR), расписание(неделя/месяц/серии/личное/группы),
финансы+долги+история изменений+сценарии+аналитика с целью, заявки, документы, инструменты,
настройки(28 выключателей), трей/уведомления/окно оплат/палитра Ctrl+K, шаблоны+рассылка,
приём оплат из пуша, подтверждение намерений оплаты, авто-приветствие и авто-поздравление.
Веб: кабинет с «Я оплатил», форма записи со всеми свободными окнами.

## Правила работы
- Файлы присылать целиком; правки группировать по файлу за этап.
- Не менять Room-схему без миграции; birth_date живёт только в облаке.
- Новые колонки — SQL-миграция, подключаемая обеими платформами одновременно.
- Формат сообщений родителям единый (эталон Reports / ReminderBuilder).

## Известные грабли
- Compose: import androidx.compose.foundation.border; Modifier.weight только в Row/Column;
  не смешивать Float и Double; локальные fun объявлять до использования; оверлеи рендерить последними.
- Android: minSdk 24 → API26+ под guard; uses-feature telephony required=false;
  NotificationListener требует ручного разрешения; X-HTTP-Method-Override для PATCH.
- Netlify: не добавлять fallback /* /index.html 200 (подменяет parent.html); кэш сбрасывать сменой ETag.