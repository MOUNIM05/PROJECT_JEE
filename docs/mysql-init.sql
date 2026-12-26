-- Executer avec un compte administrateur MySQL.
-- Creer ensuite votre utilisateur local et son mot de passe via MySQL Workbench.
CREATE DATABASE IF NOT EXISTS customer_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS ebank_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS identity_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
-- Accorder a l'utilisateur choisi les droits sur ces deux bases uniquement.
-- Chaque microservice utilise exclusivement sa propre base.
