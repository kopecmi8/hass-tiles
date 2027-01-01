import { Icon } from '../Icon';

interface CommandButtonProps {
  icon: string;
  label: string;
  disabled?: boolean;
  onClick: () => void;
}

export function CommandButton({ icon, label, disabled, onClick }: CommandButtonProps) {
  return (
    <button disabled={disabled} onClick={onClick}>
      <Icon path={icon} />
      {label}
    </button>
  );
}
